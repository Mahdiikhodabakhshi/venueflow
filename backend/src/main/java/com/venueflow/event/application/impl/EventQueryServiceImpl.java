package com.venueflow.event.application.impl;

import com.venueflow.event.application.EventQueryService;
import com.venueflow.event.application.criteria.EventCriteria;
import com.venueflow.event.application.dto.EventDto;
import com.venueflow.event.application.mapper.EventMapper;
import com.venueflow.event.domain.entities.Event;
import com.venueflow.event.infrastructure.repositories.EventRepository;
import com.venueflow.reservation.infrastructure.repositories.ReservationRepository;
import com.venueflow.shared.error.EventNotFoundException;
import com.venueflow.shared.error.InvalidRequestException;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class EventQueryServiceImpl implements EventQueryService {

    static final Set<String> SORTABLE_PROPERTIES =
            Set.of("id", "title", "startsAt", "endsAt", "capacity", "status");
    static final Sort DEFAULT_SORT = Sort.by(Sort.Order.asc("startsAt"), Sort.Order.asc("id"));

    private final EventRepository eventRepository;
    private final ReservationRepository reservationRepository;
    private final EventMapper eventMapper;

    public EventQueryServiceImpl(EventRepository eventRepository, EventMapper eventMapper) {
        this(eventRepository, null, eventMapper);
    }

    @Autowired
    public EventQueryServiceImpl(
            EventRepository eventRepository,
            ReservationRepository reservationRepository,
            EventMapper eventMapper) {
        this.eventRepository = eventRepository;
        this.reservationRepository = reservationRepository;
        this.eventMapper = eventMapper;
    }

    @Override
    public EventDto getById(Long id) {
        Event event = eventRepository.findById(id)
                .orElseThrow(() -> new EventNotFoundException(id));
        int reserved = reservationRepository == null || event.getId() == null
                ? 0
                : reservationRepository.sumConfirmedQuantityByEventId(event.getId());
        return eventMapper.toDto(event, reserved);
    }

    @Override
    public Page<EventDto> search(EventCriteria criteria, Pageable pageable) {
        validateRange(criteria);
        Pageable effective = PageRequest.of(
                pageable.getPageNumber(),
                pageable.getPageSize(),
                resolveSort(pageable.getSort()));
        Page<Event> page = eventRepository.findAll(toSpecification(criteria), effective);
        Map<Long, Integer> reservedByEventId = loadReservedQuantities(page.getContent());
        return page.map(event -> eventMapper.toDto(
                event,
                reservedByEventId.getOrDefault(event.getId(), 0)));
    }

    private Map<Long, Integer> loadReservedQuantities(List<Event> events) {
        if (reservationRepository == null || events.isEmpty()) {
            return Collections.emptyMap();
        }
        List<Long> ids = events.stream()
                .map(Event::getId)
                .filter(Objects::nonNull)
                .toList();
        if (ids.isEmpty()) {
            return Collections.emptyMap();
        }
        return reservationRepository.sumConfirmedQuantitiesByEventIds(ids).stream()
                .collect(Collectors.toMap(
                        ReservationRepository.EventReservedQuantityView::getEventId,
                        view -> view.getReservedQuantity().intValue()));
    }

    private static void validateRange(EventCriteria criteria) {
        if (criteria.startsFrom() != null && criteria.startsBefore() != null
                && !criteria.startsFrom().isBefore(criteria.startsBefore())) {
            throw new InvalidRequestException("Invalid date range.", "startsBefore",
                    "startsBefore must be after startsFrom.");
        }
    }

    private static Sort resolveSort(Sort requested) {
        if (requested.isUnsorted()) {
            return DEFAULT_SORT;
        }
        List<Sort.Order> orders = new ArrayList<>();
        for (Sort.Order order : requested) {
            if (!SORTABLE_PROPERTIES.contains(order.getProperty())) {
                throw new InvalidRequestException("Invalid sort.", "sort",
                        "Cannot sort by '" + order.getProperty() + "'. Allowed: " + new TreeSet<>(SORTABLE_PROPERTIES) + ".");
            }
            orders.add(order);
        }
        if (orders.stream().noneMatch(o -> o.getProperty().equals("id"))) {
            orders.add(Sort.Order.asc("id")); // deterministic paging
        }
        return Sort.by(orders);
    }

    private static Specification<Event> toSpecification(EventCriteria criteria) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (criteria.status() != null) {
                predicates.add(cb.equal(root.get("status"), criteria.status()));
            }
            if (criteria.startsFrom() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("startsAt"), criteria.startsFrom()));
            }
            if (criteria.startsBefore() != null) {
                predicates.add(cb.lessThan(root.get("startsAt"), criteria.startsBefore()));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }
}
