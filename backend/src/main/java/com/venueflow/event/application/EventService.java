package com.venueflow.event.application;

import com.venueflow.event.application.dto.CreateEventDto;
import com.venueflow.event.application.dto.EventDto;

/** Modifying operations on events. */
public interface EventService {

    /** Creates a new event in DRAFT status. */
    EventDto create(CreateEventDto request);

    /**
     * Publishes a DRAFT event that starts in the future.
     *
     * @throws com.venueflow.shared.error.EventNotFoundException if the event does not exist (404)
     * @throws com.venueflow.shared.error.ResourceConflictException if the event is not DRAFT or
     *         starts in the past/present (409)
     */
    EventDto publish(Long id);
}
