package com.venueflow.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.venueflow.event.domain.entities.Event;
import com.venueflow.event.domain.enums.EventStatus;
import com.venueflow.event.infrastructure.repositories.EventRepository;
import com.venueflow.reservation.infrastructure.repositories.ReservationRepository;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * End-to-end through HTTP, services, security filters, Hibernate and a real Oracle Free container
 * whose schema is created by the Liquibase changelog.
 */
@AutoConfigureMockMvc
class EventApiIT extends OracleIntegrationTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    EventRepository repository;
    @Autowired
    ReservationRepository reservationRepository;
    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void cleanTable() {
        reservationRepository.deleteAll();
        repository.deleteAll();
    }

    private static RequestPostProcessor adminAuth() {
        return oidcLogin()
                .idToken(token -> token
                        .issuer(TEST_ISSUER)
                        .subject("admin-1")
                        .claim("application_roles", List.of("ADMIN")))
                .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
    }

    private static RequestPostProcessor customerAuth() {
        return oidcLogin()
                .idToken(token -> token
                        .issuer(TEST_ISSUER)
                        .subject("customer-1")
                        .claim("application_roles", List.of("CUSTOMER")))
                .authorities(new SimpleGrantedAuthority("ROLE_CUSTOMER"));
    }

    @Test
    void createdEventIsDraftAndRoundTripsInUtc() throws Exception {
        // 11:00+02:00 is 09:00Z; the API must normalise to UTC.
        String body = """
                {"title":"  Conf  ","venueName":"Hall A","startsAt":"2026-12-01T11:00:00.123456+02:00",
                 "endsAt":"2026-12-01T19:00:00+02:00","capacity":250}""";

        String location = mvc.perform(post("/api/events")
                        .with(adminAuth())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.title").value("Conf"))
                .andExpect(jsonPath("$.startsAt").value("2026-12-01T09:00:00.123456Z"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andReturn().getResponse().getHeader("Location");

        mvc.perform(get(location).with(adminAuth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.startsAt").value("2026-12-01T09:00:00.123456Z"))
                .andExpect(jsonPath("$.endsAt").value("2026-12-01T17:00:00Z"))
                .andExpect(jsonPath("$.capacity").value(250))
                .andExpect(jsonPath("$.status").value("DRAFT"));
    }

    @Test
    void publicAndCustomerQueriesCannotExposeDraftCancelledOrCompletedEvents() throws Exception {
        long pubId = insert("Published Show", "2026-12-01T10:00:00Z", EventStatus.PUBLISHED);
        long draftId = insert("Hidden Draft", "2026-12-02T10:00:00Z", EventStatus.DRAFT);
        long cancelledId = insert("Hidden Cancelled", "2026-12-03T10:00:00Z", EventStatus.CANCELLED);
        long completedId = insert("Hidden Completed", "2026-12-04T10:00:00Z", EventStatus.COMPLETED);

        for (RequestPostProcessor auth : new RequestPostProcessor[] {null, customerAuth()}) {
            var listReq = auth == null ? get("/api/events") : get("/api/events").with(auth);
            String json = mvc.perform(listReq).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(com.jayway.jsonpath.JsonPath.<List<String>>read(json, "$.items[*].title"))
                    .containsExactly("Published Show");

            for (EventStatus hiddenStatus : List.of(EventStatus.DRAFT, EventStatus.CANCELLED, EventStatus.COMPLETED)) {
                var filteredReq = auth == null
                        ? get("/api/events?status=" + hiddenStatus)
                        : get("/api/events?status=" + hiddenStatus).with(auth);
                mvc.perform(filteredReq)
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.items").isEmpty())
                        .andExpect(jsonPath("$.totalElements").value(0));
            }

            for (long hiddenId : List.of(draftId, cancelledId, completedId)) {
                var detailReq = auth == null
                        ? get("/api/events/" + hiddenId)
                        : get("/api/events/" + hiddenId).with(auth);
                mvc.perform(detailReq).andExpect(status().isNotFound());
            }

            var pubReq = auth == null ? get("/api/events/" + pubId) : get("/api/events/" + pubId).with(auth);
            mvc.perform(pubReq).andExpect(status().isOk());
        }

        // ADMIN can query all statuses and inspect DRAFT events
        assertThat(titlesAsAdmin("status=DRAFT")).containsExactly("Hidden Draft");
        mvc.perform(get("/api/events/" + draftId).with(adminAuth())).andExpect(status().isOk());
    }

    @Test
    void domainRulesAreEnforcedWithFieldDetails() throws Exception {
        mvc.perform(post("/api/events")
                        .with(adminAuth())
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"T","venueName":"V","startsAt":"2026-12-01T10:00:00Z",
                                 "endsAt":"2026-12-01T10:00:00Z","capacity":5}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.endsAt").exists());
        assertThat(repository.count()).isZero();
    }

    @Test
    void unknownEventReturns404() throws Exception {
        mvc.perform(get("/api/events/987654"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.eventId").value(987654));
    }

    @Test
    void filtersByStatusWithInclusiveLowerAndExclusiveUpperBound() throws Exception {
        insert("A", "2026-12-01T10:00:00Z", EventStatus.PUBLISHED);
        insert("B", "2026-12-02T10:00:00Z", EventStatus.PUBLISHED);
        insert("C", "2026-12-03T10:00:00Z", EventStatus.DRAFT);
        insert("D", "2026-12-04T10:00:00Z", EventStatus.CANCELLED);

        assertThat(titlesAsAdmin("status=PUBLISHED")).containsExactly("A", "B");
        assertThat(titlesAsAdmin("status=COMPLETED")).isEmpty();
        // lower bound inclusive: B starts exactly at startsFrom
        assertThat(titlesAsAdmin("startsFrom=2026-12-02T10:00:00Z")).containsExactly("B", "C", "D");
        // upper bound exclusive: C starts exactly at startsBefore
        assertThat(titlesAsAdmin("startsBefore=2026-12-03T10:00:00Z")).containsExactly("A", "B");
        assertThat(titlesAsAdmin("startsFrom=2026-12-02T10:00:00Z&startsBefore=2026-12-04T10:00:00Z"))
                .containsExactly("B", "C");
        assertThat(titlesAsAdmin("status=PUBLISHED&startsFrom=2026-12-02T00:00:00Z")).containsExactly("B");
    }

    @Test
    void rejectsInvalidDateRange() throws Exception {
        mvc.perform(get("/api/events?startsFrom=2026-12-02T00:00:00Z&startsBefore=2026-12-01T00:00:00Z"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.startsBefore").exists());
    }

    @Test
    void paginatesDeterministicallyEvenWhenStartTimesTie() throws Exception {
        for (int i = 1; i <= 5; i++) {
            insert("E" + i, "2026-12-01T10:00:00Z", EventStatus.PUBLISHED); // identical startsAt
        }

        mvc.perform(get("/api/events?size=2&page=0"))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.hasNext").value(true))
                .andExpect(jsonPath("$.hasPrevious").value(false));
        assertThat(titlesPublic("size=2&page=0")).containsExactly("E1", "E2");
        assertThat(titlesPublic("size=2&page=1")).containsExactly("E3", "E4");
        assertThat(titlesPublic("size=2&page=2")).containsExactly("E5");
        mvc.perform(get("/api/events?size=2&page=2"))
                .andExpect(jsonPath("$.hasNext").value(false))
                .andExpect(jsonPath("$.hasPrevious").value(true));
        assertThat(titlesPublic("size=2&page=3")).isEmpty();
    }

    @Test
    void honoursAllowlistedSortAndRejectsOthers() throws Exception {
        insert("A", "2026-12-01T10:00:00Z", EventStatus.PUBLISHED);
        insert("B", "2026-12-02T10:00:00Z", EventStatus.PUBLISHED);

        assertThat(titlesPublic("sort=startsAt,desc")).containsExactly("B", "A");
        mvc.perform(get("/api/events?sort=description,asc")).andExpect(status().isBadRequest());
    }

    @Test
    void databaseItselfRejectsInvalidRows() {
        // Defence in depth: the Liquibase check constraints hold even if the application is bypassed.
        assertThatThrownBy(() -> rawInsert("0", "2026-12-01 10:00:00+00:00", "2026-12-01 11:00:00+00:00", "DRAFT"))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("CHK_EVENTS_CAPACITY");
        assertThatThrownBy(() -> rawInsert("5", "2026-12-01 11:00:00+00:00", "2026-12-01 10:00:00+00:00", "DRAFT"))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("CHK_EVENTS_DATE_ORDER");
        assertThatThrownBy(() -> rawInsert("5", "2026-12-01 10:00:00+00:00", "2026-12-01 11:00:00+00:00", "BOGUS"))
                .isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("CHK_EVENTS_STATUS");
    }

    // --- helpers -------------------------------------------------------------------------------

    private List<String> titlesPublic(String query) throws Exception {
        String json = mvc.perform(get("/api/events?" + query)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(json, "$.items[*].title");
    }

    private List<String> titlesAsAdmin(String query) throws Exception {
        String json = mvc.perform(get("/api/events?" + query).with(adminAuth()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(json, "$.items[*].title");
    }

    private long insert(String title, String startsAt, EventStatus status) {
        Instant start = Instant.parse(startsAt);
        Event event = Event.createDraft(title, null, "Venue", start, start.plusSeconds(3600), 10);
        Event saved = repository.saveAndFlush(event);
        jdbc.update("UPDATE events SET status = ? WHERE id = ?", status.name(), saved.getId());
        return saved.getId();
    }

    private void rawInsert(String capacity, String startsAt, String endsAt, String status) {
        jdbc.update("""
                INSERT INTO events (id, title, venue_name, starts_at, ends_at, capacity, status, created_at, updated_at)
                VALUES (events_seq.NEXTVAL, 'T', 'V', TO_TIMESTAMP_TZ(?, 'YYYY-MM-DD HH24:MI:SSTZH:TZM'),
                        TO_TIMESTAMP_TZ(?, 'YYYY-MM-DD HH24:MI:SSTZH:TZM'), ?, ?, SYSTIMESTAMP, SYSTIMESTAMP)""",
                startsAt, endsAt, Integer.parseInt(capacity), status);
    }
}
