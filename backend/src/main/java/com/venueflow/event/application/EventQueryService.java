package com.venueflow.event.application;

import com.venueflow.event.application.criteria.EventCriteria;
import com.venueflow.event.application.dto.EventDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Read-only operations on events. */
public interface EventQueryService {

    /** @throws com.venueflow.shared.error.EventNotFoundException if no event has this id */
    EventDto getById(Long id);

    /**
     * Lists events matching the criteria. Only allowlisted sort properties are accepted and
     * {@code id} is always appended as a tie-breaker so paging is deterministic.
     *
     * @throws com.venueflow.shared.error.InvalidRequestException for an invalid date range or sort
     */
    Page<EventDto> search(EventCriteria criteria, Pageable pageable);
}
