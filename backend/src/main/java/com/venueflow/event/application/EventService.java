package com.venueflow.event.application;

import com.venueflow.event.application.dto.CreateEventDto;
import com.venueflow.event.application.dto.EventDto;

/** Modifying operations on events. */
public interface EventService {

    /** Creates a new event in DRAFT status. */
    EventDto create(CreateEventDto request);
}
