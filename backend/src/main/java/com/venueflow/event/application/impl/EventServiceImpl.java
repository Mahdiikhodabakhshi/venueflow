package com.venueflow.event.application.impl;

import com.venueflow.event.application.EventService;
import com.venueflow.event.application.dto.CreateEventDto;
import com.venueflow.event.application.dto.EventDto;
import com.venueflow.event.application.mapper.EventMapper;
import com.venueflow.event.domain.entities.Event;
import com.venueflow.event.infrastructure.repositories.EventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EventServiceImpl implements EventService {

    private final EventRepository eventRepository;
    private final EventMapper eventMapper;

    public EventServiceImpl(EventRepository eventRepository, EventMapper eventMapper) {
        this.eventRepository = eventRepository;
        this.eventMapper = eventMapper;
    }

    @Override
    @Transactional
    public EventDto create(CreateEventDto request) {
        Event event = eventMapper.toNewEntity(request); // enforces the invariants, assigns DRAFT
        return eventMapper.toDto(eventRepository.save(event));
    }
}
