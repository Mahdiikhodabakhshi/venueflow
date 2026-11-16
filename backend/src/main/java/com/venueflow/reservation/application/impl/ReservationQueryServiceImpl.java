package com.venueflow.reservation.application.impl;

import com.venueflow.reservation.application.ReservationQueryService;
import com.venueflow.reservation.application.dto.ReservationSummaryDto;
import com.venueflow.reservation.application.mapper.ReservationMapper;
import com.venueflow.reservation.domain.entities.Reservation;
import com.venueflow.reservation.infrastructure.repositories.ReservationRepository;
import com.venueflow.shared.error.ReservationNotFoundException;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ReservationQueryServiceImpl implements ReservationQueryService {

    private final ReservationRepository reservationRepository;
    private final ReservationMapper reservationMapper;

    public ReservationQueryServiceImpl(
            ReservationRepository reservationRepository,
            ReservationMapper reservationMapper) {
        this.reservationRepository = reservationRepository;
        this.reservationMapper = reservationMapper;
    }

    @Override
    public ReservationSummaryDto getByReference(String reference) {
        String normalized = reference == null ? "" : reference.strip().toUpperCase(Locale.ROOT);
        Reservation reservation = reservationRepository.findByReference(normalized)
                .orElseThrow(() -> new ReservationNotFoundException(reference));
        return reservationMapper.toSummaryDto(reservation);
    }
}
