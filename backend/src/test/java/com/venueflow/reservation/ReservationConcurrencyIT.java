package com.venueflow.reservation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Oracle integration tests for Milestone 2: event publishing, reservation lifecycle, database
 * constraints, and concurrent reservation requests competing for the last seat.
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

    @Test
    void concurrentReservationsForLastSeatAllowExactlyOneSuccessAndPreventOverbooking() throws Exception {
        // 1. Create and publish a future event with capacity = 1.
        long eventId = createAndPublishFutureEvent("Chamber Recital", 1);

        // 2. Coordinate two competing reservation requests on separate worker threads/connections
        //    using CountDownLatch synchronization primitives (no arbitrary Thread.sleep).
        CountDownLatch readyLatch = new CountDownLatch(2);
        CountDownLatch startGate = new CountDownLatch(1);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<MvcResult> requestA = () -> {
                readyLatch.countDown();
                assertThat(startGate.await(10, TimeUnit.SECONDS)).isTrue();
                return mvc.perform(post("/api/events/" + eventId + "/reservations")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"customerName":"Customer One","customerEmail":"one@example.com","quantity":1}"""))
                        .andReturn();
            };

            Callable<MvcResult> requestB = () -> {
                readyLatch.countDown();
                assertThat(startGate.await(10, TimeUnit.SECONDS)).isTrue();
                return mvc.perform(post("/api/events/" + eventId + "/reservations")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"customerName":"Customer Two","customerEmail":"two@example.com","quantity":1}"""))
                        .andReturn();
            };

            Future<MvcResult> futureA = pool.submit(requestA);
            Future<MvcResult> futureB = pool.submit(requestB);

            assertThat(readyLatch.await(10, TimeUnit.SECONDS)).isTrue();
            startGate.countDown(); // Release both transactions simultaneously

            MvcResult resultA = futureA.get(30, TimeUnit.SECONDS);
            MvcResult resultB = futureB.get(30, TimeUnit.SECONDS);

            List<MvcResult> results = List.of(resultA, resultB);

            // 4. Verify exactly one reservation succeeded (201 Created).
            List<MvcResult> successes = results.stream()
                    .filter(r -> r.getResponse().getStatus() == 201)
                    .toList();
            assertThat(successes).hasSize(1);

            // 5. Verify the other received 409 Conflict with code INSUFFICIENT_CAPACITY and remainingCapacity = 0.
            List<MvcResult> conflicts = results.stream()
                    .filter(r -> r.getResponse().getStatus() == 409)
                    .toList();
            assertThat(conflicts).hasSize(1);

            String conflictJson = conflicts.get(0).getResponse().getContentAsString();
            assertThat(JsonPath.<String>read(conflictJson, "$.code")).isEqualTo("INSUFFICIENT_CAPACITY");
            assertThat(JsonPath.<Integer>read(conflictJson, "$.remainingCapacity")).isZero();

            // 6. Verify confirmed quantity is 1, remaining capacity is 0, and failed request left no partial row.
            mvc.perform(get("/api/events/" + eventId))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.capacity").value(1))
                    .andExpect(jsonPath("$.reservedQuantity").value(1))
                    .andExpect(jsonPath("$.remainingCapacity").value(0));

            List<Reservation> persisted = reservationRepository.findAll();
            assertThat(persisted).hasSize(1);
            assertThat(persisted.get(0).getStatus()).isEqualTo(ReservationStatus.CONFIRMED);
            assertThat(persisted.get(0).getQuantity()).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void publishReserveLookupCancelAndIdempotentRepeatCancellationLifecycle() throws Exception {
        long eventId = createDraftFutureEvent("Tech Workshop", 5);

        // Cannot reserve while event is still DRAFT
        mvc.perform(post("/api/events/" + eventId + "/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerName":"Ana","customerEmail":"ana@example.com","quantity":2}"""))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EVENT_NOT_PUBLISHED"));
        assertThat(reservationRepository.count()).isZero();

        // Publish DRAFT -> PUBLISHED
        mvc.perform(post("/api/events/" + eventId + "/publish"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.reservedQuantity").value(0))
                .andExpect(jsonPath("$.remainingCapacity").value(5));

        // Publishing an already PUBLISHED event returns 409
        mvc.perform(post("/api/events/" + eventId + "/publish"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_EVENT_STATE"));

        // Reserve 3 of 5 seats
        String createJson = mvc.perform(post("/api/events/" + eventId + "/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerName":"Ana Silva","customerEmail":"ana@example.com","quantity":3}"""))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.quantity").value(3))
                .andReturn().getResponse().getContentAsString();
        String reference = JsonPath.read(createJson, "$.reference");

        // Event detail reflects reservedQuantity = 3, remainingCapacity = 2
        mvc.perform(get("/api/events/" + eventId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reservedQuantity").value(3))
                .andExpect(jsonPath("$.remainingCapacity").value(2));

        // Public lookup by reference succeeds and omits customerName / customerEmail
        mvc.perform(get("/api/reservations/" + reference))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reference").value(reference))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.quantity").value(3))
                .andExpect(jsonPath("$.customerName").doesNotExist())
                .andExpect(jsonPath("$.customerEmail").doesNotExist());

        // Cancel reservation -> restores capacity to 5 while preserving the CANCELLED record
        mvc.perform(post("/api/reservations/" + reference + "/cancel"))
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
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerName":"Bruno","customerEmail":"bruno@example.com","quantity":4}"""))
                .andExpect(status().isCreated());

        // Repeating cancellation of the first reservation is idempotent and does NOT release capacity twice
        mvc.perform(post("/api/reservations/" + reference + "/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        mvc.perform(get("/api/events/" + eventId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reservedQuantity").value(4))
                .andExpect(jsonPath("$.remainingCapacity").value(1));

        assertThat(reservationRepository.count()).isEqualTo(2);
    }

    @Test
    void databaseConstraintsEnforcePositiveQuantityUniqueReferenceAndValidStatus() throws Exception {
        long eventId = createAndPublishFutureEvent("Constraint Check", 10);

        assertThatThrownBy(() -> rawInsertReservation(eventId, "VF-TEST000001", 0, "CONFIRMED"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("CHK_RESERVATIONS_QUANTITY");

        assertThatThrownBy(() -> rawInsertReservation(eventId, "VF-TEST000002", 2, "BOGUS"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("CHK_RESERVATIONS_STATUS");

        rawInsertReservation(eventId, "VF-DUPLICATE1", 1, "CONFIRMED");
        assertThatThrownBy(() -> rawInsertReservation(eventId, "VF-DUPLICATE1", 1, "CONFIRMED"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("UQ_RESERVATIONS_REFERENCE");
    }

    private long createDraftFutureEvent(String title, int capacity) throws Exception {
        Instant startsAt = Instant.now().plus(14, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
        Instant endsAt = startsAt.plus(3, ChronoUnit.HOURS);
        String body = """
                {"title":"%s","venueName":"Grand Hall","startsAt":"%s","endsAt":"%s","capacity":%d}"""
                .formatted(title, startsAt, endsAt, capacity);

        String response = mvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(response, "$.id")).longValue();
    }

    private long createAndPublishFutureEvent(String title, int capacity) throws Exception {
        long id = createDraftFutureEvent(title, capacity);
        mvc.perform(post("/api/events/" + id + "/publish"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));
        return id;
    }

    private void rawInsertReservation(long eventId, String reference, int quantity, String status) {
        jdbc.update("""
                INSERT INTO reservations
                    (id, reference, event_id, customer_name, customer_email, quantity, status, created_at, updated_at)
                VALUES (reservations_seq.NEXTVAL, ?, ?, 'Test User', 'test@example.com', ?, ?, SYSTIMESTAMP, SYSTIMESTAMP)
                """, reference, eventId, quantity, status);
    }
}
