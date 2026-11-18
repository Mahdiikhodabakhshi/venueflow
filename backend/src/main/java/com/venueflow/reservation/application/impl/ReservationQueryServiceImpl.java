package com.venueflow.reservation.application.impl;

import com.venueflow.configuration.CurrentUser;
import com.venueflow.reservation.application.ReservationQueryService;
import com.venueflow.reservation.application.dto.ReservationSummaryDto;
import com.venueflow.reservation.application.mapper.ReservationMapper;
import com.venueflow.reservation.domain.entities.Reservation;
import com.venueflow.reservation.infrastructure.repositories.ReservationRepository;
import com.venueflow.shared.error.InvalidRequestException;
import com.venueflow.shared.error.ReservationNotFoundException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ReservationQueryServiceImpl implements ReservationQueryService {

    static final Map<String, String> SORTABLE_PROPERTIES = Map.of(
            "id", "id",
            "createdAt", "createdAt",
            "updatedAt", "updatedAt",
            "status", "status",
            "quantity", "quantity",
            "reference", "reference",
            "startsAt", "event.startsAt",
            "eventStartsAt", "event.startsAt"
    );

    static final Sort DEFAULT_SORT = Sort.by(
            Sort.Order.desc("createdAt"),
            Sort.Order.desc("id")
    );

    private final ReservationRepository reservationRepository;
    private final ReservationMapper reservationMapper;
    private final CurrentUser currentUser;

    public ReservationQueryServiceImpl(
            ReservationRepository reservationRepository,
            ReservationMapper reservationMapper,
            CurrentUser currentUser
    ) {
        this.reservationRepository = reservationRepository;
        this.reservationMapper = reservationMapper;
        this.currentUser = currentUser;
    }

    @Override
    public Page<ReservationSummaryDto> listMyReservations(Pageable pageable) {
        var owner = currentUser.requireIdentity();
        Pageable effective = PageRequest.of(
                pageable.getPageNumber(),
                pageable.getPageSize(),
                resolveSort(pageable.getSort())
        );

        return reservationRepository
                .findAllByOwnerIssuerAndOwnerSubject(owner.issuer(), owner.subject(), effective)
                .map(reservationMapper::toSummaryDto);
    }

    @Override
    public ReservationSummaryDto getByReference(String reference) {
        var owner = currentUser.requireIdentity();

        String normalized = reference == null
                ? ""
                : reference.strip().toUpperCase(Locale.ROOT);

        Reservation reservation = reservationRepository
                .findByReferenceAndOwnerIssuerAndOwnerSubject(
                        normalized,
                        owner.issuer(),
                        owner.subject()
                )
                .orElseThrow(
                        () -> new ReservationNotFoundException(reference)
                );

        return reservationMapper.toSummaryDto(reservation);
    }

    private static Sort resolveSort(Sort requested) {
        if (requested.isUnsorted()) {
            return DEFAULT_SORT;
        }
        List<Sort.Order> orders = new ArrayList<>();
        boolean hasIdOrder = false;
        for (Sort.Order order : requested) {
            String mappedProperty = SORTABLE_PROPERTIES.get(order.getProperty());
            if (mappedProperty == null) {
                throw new InvalidRequestException(
                        "Invalid sort.",
                        "sort",
                        "Cannot sort by '" + order.getProperty() + "'. Allowed: "
                                + new TreeSet<>(SORTABLE_PROPERTIES.keySet()) + "."
                );
            }
            if (mappedProperty.equals("id")) {
                hasIdOrder = true;
            }
            orders.add(new Sort.Order(order.getDirection(), mappedProperty));
        }
        if (!hasIdOrder) {
            orders.add(Sort.Order.desc("id"));
        }
        return Sort.by(orders);
    }
}
