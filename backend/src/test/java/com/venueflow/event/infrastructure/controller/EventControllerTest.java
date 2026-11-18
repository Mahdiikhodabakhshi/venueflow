package com.venueflow.event.infrastructure.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.venueflow.configuration.SecurityConfiguration;
import com.venueflow.event.application.EventQueryService;
import com.venueflow.event.application.EventService;
import com.venueflow.event.application.criteria.EventCriteria;
import com.venueflow.event.application.dto.EventDto;
import com.venueflow.event.domain.enums.EventStatus;
import com.venueflow.shared.error.EventNotFoundException;
import com.venueflow.shared.error.ResourceConflictException;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** HTTP contract: status codes, headers, validation messages, authorization, and ProblemDetail shape. */
@WebMvcTest(EventController.class)
@Import(SecurityConfiguration.class)
class EventControllerTest {

    private static final String VALID_BODY = """
            {"title":"Conf","description":"d","venueName":"Hall A",
             "startsAt":"2026-12-01T09:00:00Z","endsAt":"2026-12-01T17:00:00Z","capacity":100}""";

    @Autowired
    MockMvc mvc;
    @MockitoBean
    EventService eventService;
    @MockitoBean
    EventQueryService eventQueryService;
    @MockitoBean
    ClientRegistrationRepository clientRegistrationRepository;

    private static EventDto dto(long id) {
        Instant t = Instant.parse("2026-12-01T09:00:00Z");
        return new EventDto(id, "Conf", "d", "Hall A", t, t.plusSeconds(3600), 100, 0, 100, EventStatus.DRAFT, t, t);
    }

    @Test
    void createReturns201WithLocationAndBody() throws Exception {
        when(eventService.create(any())).thenReturn(dto(7));

        mvc.perform(post("/api/events")
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", org.hamcrest.Matchers.endsWith("/api/events/7")))
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.status").value("DRAFT"))
                .andExpect(jsonPath("$.reservedQuantity").value(0))
                .andExpect(jsonPath("$.remainingCapacity").value(100))
                .andExpect(jsonPath("$.startsAt").value("2026-12-01T09:00:00Z"));
    }

    @Test
    void adminEndpointsRejectAnonymousCustomerAndMissingCsrf() throws Exception {
        mvc.perform(post("/api/events")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        mvc.perform(post("/api/events")
                        .with(user("alice").roles("CUSTOMER"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mvc.perform(post("/api/events/7/publish")
                        .with(user("alice").roles("CUSTOMER"))
                        .with(csrf()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        mvc.perform(post("/api/events")
                        .with(user("admin").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isForbidden());

        verifyNoInteractions(eventService);
    }

    @Test
    void publishReturns200WithPublishedEventDto() throws Exception {
        Instant t = Instant.parse("2026-12-01T09:00:00Z");
        EventDto published = new EventDto(
                7L, "Conf", "d", "Hall A", t, t.plusSeconds(3600), 100, 0, 100, EventStatus.PUBLISHED, t, t);
        when(eventService.publish(7L)).thenReturn(published);

        mvc.perform(post("/api/events/7/publish")
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.remainingCapacity").value(100));
    }

    @Test
    void publishReturns404WhenEventMissingAnd409OnInvalidState() throws Exception {
        when(eventService.publish(404L)).thenThrow(new EventNotFoundException(404L));
        when(eventService.publish(9L)).thenThrow(
                new ResourceConflictException("INVALID_EVENT_STATE", "Only DRAFT events can be published."));

        mvc.perform(post("/api/events/404/publish")
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.eventId").value(404));

        mvc.perform(post("/api/events/9/publish")
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("INVALID_EVENT_STATE"));
    }

    @Test
    void offsetTimestampsAreAccepted() throws Exception {
        when(eventService.create(any())).thenReturn(dto(1));

        mvc.perform(post("/api/events")
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY.replace("2026-12-01T09:00:00Z", "2026-12-01T11:00:00+02:00")))
                .andExpect(status().isCreated());
    }

    @Test
    void invalidFieldsAreReportedPerField() throws Exception {
        String body = """
                {"title":"  ","venueName":"","startsAt":"2026-12-01T09:00:00Z",
                 "endsAt":"2026-12-01T17:00:00Z","capacity":0}""";

        mvc.perform(post("/api/events")
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.errors.title").exists())
                .andExpect(jsonPath("$.errors.venueName").exists())
                .andExpect(jsonPath("$.errors.capacity").exists());
        verifyNoInteractions(eventService);
    }

    @Test
    void tooLongTextIsRejected() throws Exception {
        String body = VALID_BODY.replace("\"Conf\"", "\"" + "x".repeat(151) + "\"");

        mvc.perform(post("/api/events")
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.title").exists());
    }

    @Test
    void serverManagedPropertiesCannotBeSetByClients() throws Exception {
        for (String field : List.of("\"id\":5", "\"status\":\"PUBLISHED\"", "\"createdAt\":\"2020-01-01T00:00:00Z\"")) {
            mvc.perform(post("/api/events")
                            .with(user("admin").roles("ADMIN"))
                            .with(csrf())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(VALID_BODY.replaceFirst("\\{", "{" + field + ",")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors").isNotEmpty());
        }
        verifyNoInteractions(eventService);
    }

    @Test
    void timestampWithoutOffsetIsRejected() throws Exception {
        mvc.perform(post("/api/events")
                        .with(user("admin").roles("ADMIN"))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY.replace("2026-12-01T09:00:00Z", "2026-12-01T09:00:00")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.startsAt").exists());
    }

    @Test
    void missingEventReturns404ProblemDetail() throws Exception {
        when(eventQueryService.getById(99L)).thenThrow(new EventNotFoundException(99L));

        mvc.perform(get("/api/events/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.eventId").value(99))
                .andExpect(jsonPath("$.trace").doesNotExist());
    }

    @Test
    void nonNumericIdReturns400() throws Exception {
        mvc.perform(get("/api/events/abc")).andExpect(status().isBadRequest());
    }

    @Test
    void listReturnsExplicitPageEnvelopeAndPassesFilters() throws Exception {
        when(eventQueryService.search(any(), any()))
                .thenReturn(new PageImpl<>(List.of(dto(1)), PageRequest.of(1, 5), 11));

        mvc.perform(get("/api/events?status=PUBLISHED&startsFrom=2026-12-01T00:00:00Z"
                        + "&startsBefore=2026-12-31T00:00:00Z&page=1&size=5&sort=startsAt,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.totalElements").value(11))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.hasNext").value(true))
                .andExpect(jsonPath("$.hasPrevious").value(true))
                .andExpect(jsonPath("$.pageable").doesNotExist());

        ArgumentCaptor<EventCriteria> criteria = ArgumentCaptor.forClass(EventCriteria.class);
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(eventQueryService).search(criteria.capture(), pageable.capture());
        org.assertj.core.api.Assertions.assertThat(criteria.getValue()).isEqualTo(new EventCriteria(
                EventStatus.PUBLISHED, Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2026-12-31T00:00:00Z")));
        org.assertj.core.api.Assertions.assertThat(pageable.getValue().getSort().getOrderFor("startsAt").isDescending())
                .isTrue();
    }

    @Test
    void listUsesDefaultPagingWhenNoParametersAreGiven() throws Exception {
        when(eventQueryService.search(any(), any())).thenReturn(new PageImpl<>(List.of()));

        mvc.perform(get("/api/events")).andExpect(status().isOk());

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(eventQueryService).search(eq(new EventCriteria(null, null, null)), pageable.capture());
        org.assertj.core.api.Assertions.assertThat(pageable.getValue().getPageNumber()).isZero();
        org.assertj.core.api.Assertions.assertThat(pageable.getValue().getPageSize()).isEqualTo(20);
    }

    @Test
    void invalidQueryParametersReturn400() throws Exception {
        for (String query : List.of("size=101", "size=0", "page=-1", "status=BOGUS", "startsFrom=yesterday",
                "sort=startsAt,sideways", "page=abc")) {
            mvc.perform(get("/api/events?" + query))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400));
        }
        verifyNoInteractions(eventQueryService);
    }
}
