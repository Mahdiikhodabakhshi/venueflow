package com.venueflow.event.application.criteria;

import com.venueflow.event.domain.enums.EventStatus;
import java.time.Instant;

/**
 * Optional filters for listing events. The date range applies to {@code startsAt}:
 * {@code startsFrom} is inclusive, {@code startsBefore} is exclusive.
 */
public record EventCriteria(EventStatus status, Instant startsFrom, Instant startsBefore) {
}
