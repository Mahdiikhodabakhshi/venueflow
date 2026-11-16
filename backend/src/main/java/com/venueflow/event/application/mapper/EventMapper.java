package com.venueflow.event.application.mapper;

import com.venueflow.event.application.dto.CreateEventDto;
import com.venueflow.event.application.dto.EventDto;
import com.venueflow.event.domain.entities.Event;
import org.springframework.stereotype.Component;

/** Explicit hand-written mapping between DTOs and the entity. */
@Component
public class EventMapper {

    /** Text is trimmed; a blank description is stored as null. */
    public Event toNewEntity(CreateEventDto dto) {
        String description = dto.description() == null || dto.description().isBlank()
                ? null
                : dto.description().strip();
        return Event.createDraft(
                dto.title().strip(),
                description,
                dto.venueName().strip(),
                dto.startsAt(),
                dto.endsAt(),
                dto.capacity());
    }

    public EventDto toDto(Event event) {
        return toDto(event, 0);
    }

    public EventDto toDto(Event event, int reservedQuantity) {
        int safeReserved = Math.max(0, reservedQuantity);
        int remainingCapacity = Math.max(0, event.getCapacity() - safeReserved);
        return new EventDto(
                event.getId(),
                event.getTitle(),
                event.getDescription(),
                event.getVenueName(),
                event.getStartsAt(),
                event.getEndsAt(),
                event.getCapacity(),
                safeReserved,
                remainingCapacity,
                event.getStatus(),
                event.getCreatedAt(),
                event.getUpdatedAt());
    }
}
