package com.venueflow.event.application.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.venueflow.event.application.criteria.EventCriteria;
import com.venueflow.event.application.mapper.EventMapper;
import com.venueflow.event.domain.entities.Event;
import com.venueflow.event.infrastructure.repositories.EventRepository;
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

/** Rules that live in the query service. Actual filtering is verified against Oracle in EventApiIT. */
class EventQueryServiceImplTest {

    private final EventRepository repository = mock(EventRepository.class);
    private final EventQueryServiceImpl service = new EventQueryServiceImpl(repository, new EventMapper());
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
        when(repository.findById(1L)).thenReturn(Optional.of(event));

        assertThat(service.getById(1L).title()).isEqualTo("Conf");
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
