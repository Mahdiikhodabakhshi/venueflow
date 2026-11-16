package com.venueflow.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
import org.springframework.test.web.servlet.MockMvc;

/**
 * End-to-end through HTTP, services, Hibernate and a real Oracle Free container whose schema is
 * created by the Liquibase changelog. The context only starts if {@code ddl-auto=validate}
 * accepts the entity mapping against that schema, so startup itself verifies the mapping.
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

    @Test
    void createdEventIsDraftAndRoundTripsInUtc() throws Exception {
        // 11:00+02:00 is 09:00Z; the API must normalise to UTC.
        String body = """
                {"title":"  Conf  ","venueName":"Hall A","startsAt":"2026-12-01T11:00:00.123456+02:00",
                 "endsAt":"2026-12-01T19:00:00+02:00","capacity":250}""";

        String location = mvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.title").value("Conf"))
                .andExpect(jsonPath("$.startsAt").value("2026-12-01T09:00:00.123456Z"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andReturn().getResponse().getHeader("Location");

        mvc.perform(get(location))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.startsAt").value("2026-12-01T09:00:00.123456Z"))
                .andExpect(jsonPath("$.endsAt").value("2026-12-01T17:00:00Z"))
                .andExpect(jsonPath("$.capacity").value(250))
                .andExpect(jsonPath("$.status").value("DRAFT"));
    }

    @Test
    void domainRulesAreEnforcedWithFieldDetails() throws Exception {
        mvc.perform(post("/api/events").contentType(MediaType.APPLICATION_JSON).content("""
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

        assertThat(titles("status=PUBLISHED")).containsExactly("A", "B");
        assertThat(titles("status=COMPLETED")).isEmpty();
        // lower bound inclusive: B starts exactly at startsFrom
        assertThat(titles("startsFrom=2026-12-02T10:00:00Z")).containsExactly("B", "C", "D");
        // upper bound exclusive: C starts exactly at startsBefore
        assertThat(titles("startsBefore=2026-12-03T10:00:00Z")).containsExactly("A", "B");
        assertThat(titles("startsFrom=2026-12-02T10:00:00Z&startsBefore=2026-12-04T10:00:00Z"))
                .containsExactly("B", "C");
        assertThat(titles("status=PUBLISHED&startsFrom=2026-12-02T00:00:00Z")).containsExactly("B");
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
            insert("E" + i, "2026-12-01T10:00:00Z", EventStatus.DRAFT); // identical startsAt
        }

        mvc.perform(get("/api/events?size=2&page=0"))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.hasNext").value(true))
                .andExpect(jsonPath("$.hasPrevious").value(false));
        assertThat(titles("size=2&page=0")).containsExactly("E1", "E2");
        assertThat(titles("size=2&page=1")).containsExactly("E3", "E4");
        assertThat(titles("size=2&page=2")).containsExactly("E5");
        mvc.perform(get("/api/events?size=2&page=2"))
                .andExpect(jsonPath("$.hasNext").value(false))
                .andExpect(jsonPath("$.hasPrevious").value(true));
        assertThat(titles("size=2&page=3")).isEmpty();
    }

    @Test
    void honoursAllowlistedSortAndRejectsOthers() throws Exception {
        insert("A", "2026-12-01T10:00:00Z", EventStatus.DRAFT);
        insert("B", "2026-12-02T10:00:00Z", EventStatus.DRAFT);

        assertThat(titles("sort=startsAt,desc")).containsExactly("B", "A");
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

    private List<String> titles(String query) throws Exception {
        String json = mvc.perform(get("/api/events?" + query)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return com.jayway.jsonpath.JsonPath.read(json, "$.items[*].title");
    }

    /** Statuses other than DRAFT cannot be created through the API in milestone 1, so insert directly. */
    private void insert(String title, String startsAt, EventStatus status) {
        Instant start = Instant.parse(startsAt);
        Event event = Event.createDraft(title, null, "Venue", start, start.plusSeconds(3600), 10);
        Event saved = repository.saveAndFlush(event);
        jdbc.update("UPDATE events SET status = ? WHERE id = ?", status.name(), saved.getId());
    }

    private void rawInsert(String capacity, String startsAt, String endsAt, String status) {
        jdbc.update("""
                INSERT INTO events (id, title, venue_name, starts_at, ends_at, capacity, status, created_at, updated_at)
                VALUES (events_seq.NEXTVAL, 'T', 'V', TO_TIMESTAMP_TZ(?, 'YYYY-MM-DD HH24:MI:SSTZH:TZM'),
                        TO_TIMESTAMP_TZ(?, 'YYYY-MM-DD HH24:MI:SSTZH:TZM'), ?, ?, SYSTIMESTAMP, SYSTIMESTAMP)""",
                startsAt, endsAt, Integer.parseInt(capacity), status);
    }
}
