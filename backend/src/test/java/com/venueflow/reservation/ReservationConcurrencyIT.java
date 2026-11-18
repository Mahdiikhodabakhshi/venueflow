package com.venueflow.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.venueflow.event.OracleIntegrationTest;
import com.venueflow.event.infrastructure.repositories.EventRepository;
import com.venueflow.reservation.domain.entities.Reservation;
import com.venueflow.reservation.domain.enums.ReservationStatus;
import com.venueflow.reservation.infrastructure.repositories.ReservationRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Oracle integration tests for Milestones 2 & 3: event publishing, reservation lifecycle,
 * database constraints, concurrent overbooking protection, OIDC ownership isolation, and
 * owner-filtered My Reservations pagination.
 */
@AutoConfigureMockMvc
class ReservationConcurrencyIT extends OracleIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    EventRepository eventRepository;
    @Autowired
    ReservationRepository reservationRepository;
    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void cleanDatabase() {
        reservationRepository.deleteAll();
        eventRepository.deleteAll();
    }

    private static RequestPostProcessor adminAuth() {
        return oidcLogin()
                .idToken(token -> token
                        .issuer(TEST_ISSUER)
                        .subject("admin-1")
                        .claim("application_roles", List.of("ADMIN")))
                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    }

    private static RequestPostProcessor customerAuth(String subject) {
        return oidcLogin()
                .idToken(token -> token
                        .issuer(TEST_ISSUER)
                        .subject(subject)
                        .claim("application_roles", List.of("CUSTOMER")))
                .authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"));
    }

    private static RequestPostProcessor adminAndCustomerAuth(String subject) {
        return oidcLogin()
                .idToken(token -> token
                        .issuer(TEST_ISSUER)
                        .subject(subject)
                        .claim("application_roles", List.of("ADMIN", "CUSTOMER")))
                .authorities(
                        new SimpleGrantedAuthority("ROLE_ADMIN"),
                        new SimpleGrantedAuthority("ROLE_CUSTOMER"));
    }

    @Test
    void concurrentReservationsForLastSeatAllowExactlyOneSuccessAndPreventOverbooking() throws Exception {
        long eventId = createAndPublishFutureEvent("Chamber Recital", 1);

        CountDownLatch readyLatch = new CountDownLatch(2);
        CountDownLatch startGate = new CountDownLatch(1);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<MvcResult> requestA = () -> {
                readyLatch.countDown();
                assertThat(startGate.await(10, TimeUnit.SECONDS)).isTrue();
                return mvc.perform(post("/api/events/" + eventId + "/reservations")
                                .with(customerAuth("cust-one"))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"customerName":"Customer One","customerEmail":"one@example.com","quantity":1}"""))
                        .andReturn();
            };

            Callable<MvcResult> requestB = () -> {
                readyLatch.countDown();
                assertThat(startGate.await(10, TimeUnit.SECONDS)).isTrue();
                return mvc.perform(post("/api/events/" + eventId + "/reservations")
                                .with(customerAuth("cust-two"))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"customerName":"Customer Two","customerEmail":"two@example.com","quantity":1}"""))
                        .andReturn();
            };

            Future<MvcResult> futureA = pool.submit(requestA);
            Future<MvcResult> futureB = pool.submit(requestB);

            assertThat(readyLatch.await(10, TimeUnit.SECONDS)).isTrue();
            startGate.countDown();

            MvcResult resultA = futureA.get(30, TimeUnit.SECONDS);
            MvcResult resultB = futureB.get(30, TimeUnit.SECONDS);

            List<MvcResult> results = List.of(resultA, resultB);

            List<MvcResult> successes = results.stream()
                    .filter(r -> r.getResponse().getStatus() == 201)
                    .toList();
            assertThat(successes).hasSize(1);

            List<MvcResult> conflicts = results.stream()
                    .filter(r -> r.getResponse().getStatus() == 409)
                    .toList();
            assertThat(conflicts).hasSize(1);

            String conflictJson = conflicts.get(0).getResponse().getContentAsString();
            assertThat(JsonPath.<String>read(conflictJson, "$.code")).isEqualTo("INSUFFICIENT_CAPACITY");
            assertThat(JsonPath.<Integer>read(conflictJson, "$.remainingCapacity")).isZero();

            mvc.perform(get("/api/events/" + eventId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.capacity").value(1))
                    .andExpect(jsonPath("$.reservedQuantity").value(1))
                    .andExpect(jsonPath("$.remainingCapacity").value(0));

            List<Reservation> persisted = reservationRepository.findAll();
            assertThat(persisted).hasSize(1);
            assertThat(persisted.get(0).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
            assertThat(persisted.get(0).getQuantity()).isEqualTo(1);
            assertThat(persisted.get(0).getOwnerIssuer()).isEqualTo(TEST_ISSUER);
            assertThat(persisted.get(0).getOwnerSubject()).isIn("cust-one", "cust-two");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void publishReserveLookupCancelAndIdempotentRepeatCancellationLifecycle() throws Exception {
        long eventId = createDraftFutureEvent("Tech Workshop", 5);

        // Cannot reserve while event is still DRAFT
        mvc.perform(post("/api/events/" + eventId + "/reservations")
                        .with(customerAuth("cust-ana"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerName":"Ana","customerEmail":"ana@example.com","quantity":2}"""))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EVENT_NOT_PUBLISHED"));
        assertThat(reservationRepository.count()).isZero();

        // Publish DRAFT -> PUBLISHED
        mvc.perform(post("/api/events/" + eventId + "/publish")
                        .with(adminAuth())
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.reservedQuantity").value(0))
                .andExpect(jsonPath("$.remainingCapacity").value(5));

        // Publishing an already PUBLISHED event returns 409
        mvc.perform(post("/api/events/" + eventId + "/publish")
                        .with(adminAuth())
                        .with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_EVENT_STATE"));

        // Reserve 3 of 5 seats as Ana
        String createJson = mvc.perform(post("/api/events/" + eventId + "/reservations")
                        .with(customerAuth("cust-ana"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerName":"Ana Silva","customerEmail":"ana@example.com","quantity":3}"""))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.quantity").value(3))
                .andReturn().getResponse().getContentAsString();
        String reference = JsonPath.read(createJson, "$.reference");

        mvc.perform(get("/api/events/" + eventId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reservedQuantity").value(3))
                .andExpect(jsonPath("$.remainingCapacity").value(2));

        // Owner lookup by reference succeeds and omits customerName / customerEmail
        mvc.perform(get("/api/reservations/" + reference).with(customerAuth("cust-ana")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reference").value(reference))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.quantity").value(3))
                .andExpect(jsonPath("$.customerName").doesNotExist())
                .andExpect(jsonPath("$.customerEmail").doesNotExist());

        // Cancel reservation -> restores capacity to 5 while preserving the CANCELLED record
        mvc.perform(post("/api/reservations/" + reference + "/cancel")
                        .with(customerAuth("cust-ana"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.customerName").doesNotExist())
                .andExpect(jsonPath("$.customerEmail").doesNotExist());

        mvc.perform(get("/api/events/" + eventId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reservedQuantity").value(0))
                .andExpect(jsonPath("$.remainingCapacity").value(5));

        // Reserve 4 seats with another customer now that capacity was restored
        mvc.perform(post("/api/events/" + eventId + "/reservations")
                        .with(customerAuth("cust-bruno"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerName":"Bruno","customerEmail":"bruno@example.com","quantity":4}"""))
                .andExpect(status().isCreated());

        // Repeating cancellation of Ana's reservation is idempotent and does NOT release capacity twice
        mvc.perform(post("/api/reservations/" + reference + "/cancel")
                        .with(customerAuth("cust-ana"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        mvc.perform(get("/api/events/" + eventId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reservedQuantity").value(4))
                .andExpect(jsonPath("$.remainingCapacity").value(1));

        assertThat(reservationRepository.count()).isEqualTo(2);
    }

    @Test
    void myReservationsListsOnlyOwnedReservationsWithPaginationAndExcludesLegacy() throws Exception {
        long eventId = createAndPublishFutureEvent("Jazz Night", 50);

        String refA1 = createReservation("cust-a", eventId, "Alice", "alice@example.com", 1);
        String refA2 = createReservation("cust-a", eventId, "Alice", "alice@example.com", 2);
        String refA3 = createReservation("cust-a", eventId, "Alice", "alice@example.com", 3);
        String refB1 = createReservation("cust-b", eventId, "Bob", "bob@example.com", 2);
        String refB2 = createReservation("cust-b", eventId, "Bob", "bob@example.com", 1);

        // Unowned legacy row even with matching customer email must never be returned to Alice
        rawInsertReservation(eventId, "VF-LEGACYEMAIL1", "alice@example.com", 1, "CONFIRMED");

        String page0Json = mvc.perform(get("/api/reservations?page=0&size=2")
                        .with(customerAuth("cust-a")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.hasNext").value(true))
                .andExpect(jsonPath("$.hasPrevious").value(false))
                .andExpect(jsonPath("$.items[0].customerName").doesNotExist())
                .andExpect(jsonPath("$.items[0].customerEmail").doesNotExist())
                .andReturn().getResponse().getContentAsString();

        String page1Json = mvc.perform(get("/api/reservations?page=1&size=2")
                        .with(customerAuth("cust-a")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.hasNext").value(false))
                .andExpect(jsonPath("$.hasPrevious").value(true))
                .andReturn().getResponse().getContentAsString();

        List<String> aliceRefs = new java.util.ArrayList<>();
        aliceRefs.addAll(JsonPath.read(page0Json, "$.items[*].reference"));
        aliceRefs.addAll(JsonPath.read(page1Json, "$.items[*].reference"));
        assertThat(aliceRefs).containsExactlyInAnyOrder(refA1, refA2, refA3);
        assertThat(aliceRefs).doesNotContain(refB1, refB2, "VF-LEGACYEMAIL1");

        // Bob only sees Bob's 2 reservations
        String bobJson = mvc.perform(get("/api/reservations?page=0&size=10")
                        .with(customerAuth("cust-b")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andReturn().getResponse().getContentAsString();
        assertThat(JsonPath.<List<String>>read(bobJson, "$.items[*].reference"))
                .containsExactlyInAnyOrder(refB1, refB2);

        // ADMIN without CUSTOMER role gets 403; ADMIN+CUSTOMER only sees their own (0 here)
        mvc.perform(get("/api/reservations").with(adminAuth())).andExpect(status().isForbidden());
        mvc.perform(get("/api/reservations").with(adminAndCustomerAuth("admin-cust-1")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void customerCannotReadOrCancelAnotherCustomersOrLegacyReservation() throws Exception {
        long eventId = createAndPublishFutureEvent("Acoustic Evening", 20);
        String refB = createReservation("cust-b", eventId, "Bob", "bob@example.com", 2);
        rawInsertReservation(eventId, "VF-LEGACY0001", "alice@example.com", 2, "CONFIRMED");

        // Customer A cannot access Customer B's reservation (404, not 403/200)
        mvc.perform(get("/api/reservations/" + refB).with(customerAuth("cust-a")))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/reservations/" + refB + "/cancel")
                        .with(customerAuth("cust-a"))
                        .with(csrf()))
                .andExpect(status().isNotFound());

        // Customer A cannot access or cancel unowned legacy reservation (404)
        mvc.perform(get("/api/reservations/VF-LEGACY0001").with(customerAuth("cust-a")))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/reservations/VF-LEGACY0001/cancel")
                        .with(customerAuth("cust-a"))
                        .with(csrf()))
                .andExpect(status().isNotFound());

        // Admin+Customer also has no ownership bypass for Customer B's reservation
        mvc.perform(get("/api/reservations/" + refB).with(adminAndCustomerAuth("admin-cust-1")))
                .andExpect(status().isNotFound());

        // Verify Bob's reservation remained CONFIRMED
        mvc.perform(get("/api/reservations/" + refB).with(customerAuth("cust-b")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
    }

    @Test
    void databaseConstraintsEnforcePositiveQuantityUniqueReferenceValidStatusAndOwnerPair() throws Exception {
        long eventId = createAndPublishFutureEvent("Constraint Check", 10);

        assertThatThrownBy(() -> rawInsertReservation(eventId, "VF-TEST000001", "test@example.com", 0, "CONFIRMED"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("CHK_RESERVATIONS_QUANTITY");

        assertThatThrownBy(() -> rawInsertReservation(eventId, "VF-TEST000002", "test@example.com", 2, "BOGUS"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("CHK_RESERVATIONS_STATUS");

        rawInsertReservation(eventId, "VF-DUPLICATE1", "test@example.com", 1, "CONFIRMED");
        assertThatThrownBy(() -> rawInsertReservation(eventId, "VF-DUPLICATE1", "test@example.com", 1, "CONFIRMED"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("UQ_RESERVATIONS_REFERENCE");

        // Ownership pair constraint: both owner_issuer and owner_subject must be null or both non-null
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO reservations
                    (id, reference, event_id, customer_name, customer_email, quantity, status,
                     owner_issuer, owner_subject, created_at, updated_at)
                VALUES (reservations_seq.NEXTVAL, 'VF-BADOWNER1', ?, 'Test User', 'test@example.com',
                        1, 'CONFIRMED', 'https://issuer.example.com', NULL, SYSTIMESTAMP, SYSTIMESTAMP)
                """, eventId))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("CK_RES_OWNER_PAIR");
    }

    private long createDraftFutureEvent(String title, int capacity) throws Exception {
        Instant startsAt = Instant.now().plus(14, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        Instant endsAt = startsAt.plus(3, ChronoUnit.HOURS);
        String body = """
                {"title":"%s","venueName":"Grand Hall","startsAt":"%s","endsAt":"%s","capacity":%d}"""
                .formatted(title, startsAt, endsAt, capacity);

        String response = mvc.perform(post("/api/events")
                        .with(adminAuth())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(response, "$.id")).longValue();
    }

    private long createAndPublishFutureEvent(String title, int capacity) throws Exception {
        long id = createDraftFutureEvent(title, capacity);
        mvc.perform(post("/api/events/" + id + "/publish")
                        .with(adminAuth())
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));
        return id;
    }

    private String createReservation(String subject, long eventId, String name, String email, int quantity)
            throws Exception {
        String json = mvc.perform(post("/api/events/" + eventId + "/reservations")
                        .with(customerAuth(subject))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerName":"%s","customerEmail":"%s","quantity":%d}"""
                                .formatted(name, email, quantity)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(json, "$.reference");
    }

    private void rawInsertReservation(long eventId, String reference, String email, int quantity, String status) {
        jdbc.update("""
                INSERT INTO reservations
                    (id, reference, event_id, customer_name, customer_email, quantity, status, created_at, updated_at)
                VALUES (reservations_seq.NEXTVAL, ?, ?, 'Test User', ?, ?, ?, SYSTIMESTAMP, SYSTIMESTAMP)
                """, reference, eventId, email, quantity, status);
    }
}
