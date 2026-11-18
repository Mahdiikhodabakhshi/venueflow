package com.venueflow.event.application.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.venueflow.configuration.ApplicationRole;
import com.venueflow.configuration.CurrentUser;
import com.venueflow.event.application.criteria.EventCriteria;
import com.venueflow.event.application.dto.EventDto;
import com.venueflow.event.application.mapper.EventMapper;
import com.venueflow.event.domain.entities.Event;
import com.venueflow.event.domain.enums.EventStatus;
import com.venueflow.event.infrastructure.repositories.EventRepository;
import com.venueflow.reservation.infrastructure.repositories.ReservationRepository;
import com.venueflow.shared.error.EventNotFoundException;
import com.venueflow.shared.error.InvalidRequestException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.util.ReflectionTestUtils;

/** Rules that live in the query service. Actual filtering is verified against Oracle in EventApiIT. */
class EventQueryServiceImplTest {

    private final EventRepository repository = mock(EventRepository.class);
    private final ReservationRepository reservationRepository = mock(ReservationRepository.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final EventQueryServiceImpl service = new EventQueryServiceImpl(
            repository,
            reservationRepository,
            new EventMapper(),
            currentUser
    );
    private final EventCriteria noFilter = new EventCriteria(null, null, null);

    @BeforeEach
    @SuppressWarnings("unchecked")
    void stubRepository() {
        when(repository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(Page.empty());
    }

    @Test
    void missingEventRaisesNotFound() {
        when(repository.findById(42L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getById(42L))
                .isInstanceOfSatisfying(EventNotFoundException.class, e -> assertThat(e.getEventId()).isEqualTo(42L));
    }

    @Test
    void foundEventIsMappedToDto() {
        Event event = Event.createDraft("Conf", null, "Hall", Instant.parse("2026-12-01T09:00:00Z"),
                Instant.parse("2026-12-01T10:00:00Z"), 5);
        event.publish(Instant.parse("2026-11-01T00:00:00Z"));
        ReflectionTestUtils.setField(event, "id", 1L);
        when(repository.findById(1L)).thenReturn(Optional.of(event));
        when(reservationRepository.sumConfirmedQuantityByEventId(1L)).thenReturn(2);

        EventDto dto = service.getById(1L);

        assertThat(dto.title()).isEqualTo("Conf");
        assertThat(dto.reservedQuantity()).isEqualTo(2);
        assertThat(dto.remainingCapacity()).isEqualTo(3);
    }

    @Test
    void nonAdminCannotViewDraftEvent() {
        Event event = Event.createDraft("Conf", null, "Hall", Instant.parse("2026-12-01T09:00:00Z"),
                Instant.parse("2026-12-01T10:00:00Z"), 5);
        ReflectionTestUtils.setField(event, "id", 1L);
        when(repository.findById(1L)).thenReturn(Optional.of(event));
        when(currentUser.hasRole(ApplicationRole.ADMIN)).thenReturn(false);

        assertThatThrownBy(() -> service.getById(1L))
                .isInstanceOfSatisfying(EventNotFoundException.class, e -> assertThat(e.getEventId()).isEqualTo(1L));
    }

    @Test
    void adminCanViewDraftEvent() {
        Event event = Event.createDraft("Conf", null, "Hall", Instant.parse("2026-12-01T09:00:00Z"),
                Instant.parse("2026-12-01T10:00:00Z"), 5);
        ReflectionTestUtils.setField(event, "id", 1L);
        when(repository.findById(1L)).thenReturn(Optional.of(event));
        when(currentUser.hasRole(ApplicationRole.ADMIN)).thenReturn(true);

        EventDto dto = service.getById(1L);

        assertThat(dto.title()).isEqualTo("Conf");
        assertThat(dto.status()).isEqualTo(EventStatus.DRAFT);
    }

    @Test
    void searchMapsEventsAndAggregatesReservedQuantities() {
        Event event = Event.createDraft("Conf", null, "Hall", Instant.parse("2026-12-01T09:00:00Z"),
                Instant.parse("2026-12-01T10:00:00Z"), 10);
        event.publish(Instant.parse("2026-11-01T00:00:00Z"));
        ReflectionTestUtils.setField(event, "id", 1L);

        when(repository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(event)));

        ReservationRepository.EventReservedQuantityView view = mock(ReservationRepository.EventReservedQuantityView.class);
        when(view.getEventId()).thenReturn(1L);
        when(view.getReservedQuantity()).thenReturn(4L);
        when(reservationRepository.sumConfirmedQuantitiesByEventIds(List.of(1L))).thenReturn(List.of(view));

        Page<EventDto> result = service.search(noFilter, PageRequest.of(0, 20));

        assertThat(result.getContent()).hasSize(1);
        EventDto dto = result.getContent().get(0);
        assertThat(dto.title()).isEqualTo("Conf");
        assertThat(dto.reservedQuantity()).isEqualTo(4);
        assertThat(dto.remainingCapacity()).isEqualTo(6);
    }

    @Test
    void rejectsRangeWhereLowerBoundIsNotBeforeUpperBound() {
        Instant t = Instant.parse("2026-12-01T00:00:00Z");

        for (Instant before : List.of(t, t.minusSeconds(1))) {
            assertThatThrownBy(() -> service.search(new EventCriteria(null, t, before), PageRequest.of(0, 20)))
                    .isInstanceOf(InvalidRequestException.class);
        }
    }

    @Test
    void defaultSortIsStartsAtThenId() {
        service.search(noFilter, PageRequest.of(0, 20));

        assertThat(capturedSort()).isEqualTo(Sort.by(Sort.Order.asc("startsAt"), Sort.Order.asc("id")));
    }

    @Test
    void idTieBreakerIsAppendedToRequestedSort() {
        service.search(noFilter, PageRequest.of(0, 20, Sort.by(Sort.Order.desc("capacity"))));

        assertThat(capturedSort()).isEqualTo(Sort.by(Sort.Order.desc("capacity"), Sort.Order.asc("id")));
    }

    @Test
    void rejectsSortPropertiesOutsideTheAllowlist() {
        assertThatThrownBy(() -> service.search(noFilter, PageRequest.of(0, 20, Sort.by("description"))))
                .isInstanceOf(InvalidRequestException.class);
    }

    private Sort capturedSort() {
        ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
        verify(repository).findAll(any(Specification.class), captor.capture());
        return captor.getValue().getSort();
    }
}
