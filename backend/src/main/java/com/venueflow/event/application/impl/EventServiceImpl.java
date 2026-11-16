package com.venueflow.event.application.impl;

import com.venueflow.event.application.EventService;
import com.venueflow.event.application.dto.CreateEventDto;
import com.venueflow.event.application.dto.EventDto;
import com.venueflow.event.application.mapper.EventMapper;
import com.venueflow.event.domain.entities.Event;
import com.venueflow.event.infrastructure.repositories.EventRepository;
import com.venueflow.reservation.infrastructure.repositories.ReservationRepository;
import com.venueflow.shared.error.EventNotFoundException;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EventServiceImpl implements EventService {

    private final EventRepository eventRepository;
    private final ReservationRepository reservationRepository;
    private final EventMapper eventMapper;

    public EventServiceImpl(EventRepository eventRepository, EventMapper eventMapper) {
        this(eventRepository, null, eventMapper);
    }

    @Autowired
    public EventServiceImpl(
            EventRepository eventRepository,
            ReservationRepository reservationRepository,
            EventMapper eventMapper) {
        this.eventRepository = eventRepository;
        this.reservationRepository = reservationRepository;
        this.eventMapper = eventMapper;
    }

    @Override
    @Transactional
    public EventDto create(CreateEventDto request) {
        Event event = eventMapper.toNewEntity(request); // enforces the invariants, assigns DRAFT
        return eventMapper.toDto(eventRepository.save(event), 0);
    }

    @Override
    @Transactional
    public EventDto publish(Long id) {
        Event event = eventRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new EventNotFoundException(id));
        event.publish(Instant.now());
        Event saved = eventRepository.save(event);
        int reserved = reservationRepository == null
                ? 0
                : reservationRepository.sumConfirmedQuantityByEventId(saved.getId());
        return eventMapper.toDto(saved, reserved);
    }
}
