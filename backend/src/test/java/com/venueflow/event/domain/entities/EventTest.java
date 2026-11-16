package com.venueflow.event.domain.entities;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.venueflow.event.domain.enums.EventStatus;
import com.venueflow.shared.error.InvalidRequestException;
import com.venueflow.shared.error.ResourceConflictException;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class EventTest {

    private static final Instant START = Instant.parse("2026-12-01T09:00:00Z");
    private static final Instant END = Instant.parse("2026-12-01T17:00:00Z");

    @Test
    void newEventsAreAlwaysDrafts() {
        Event event = Event.createDraft("Conf", null, "Hall A", START, END, 100);

        assertThat(event.getStatus()).isEqualTo(EventStatus.DRAFT);
        assertThat(event.getId()).isNull(); // assigned by the database sequence, never by the caller
    }

    @Test
    void timestampsAreTruncatedToOracleMicrosecondPrecision() {
        Instant nanos = Instant.parse("2026-12-01T09:00:00.123456789Z");

        Event event = Event.createDraft("Conf", null, "Hall A", nanos, END, 100);

        assertThat(event.getStartsAt()).isEqualTo(Instant.parse("2026-12-01T09:00:00.123456Z"));
    }

    @Test
    void rejectsZeroOrNegativeCapacity() {
        for (int capacity : new int[] {0, -5}) {
            assertThatThrownBy(() -> Event.createDraft("Conf", null, "Hall A", START, END, capacity))
                    .isInstanceOfSatisfying(InvalidRequestException.class,
                            e -> assertThat(e.getFieldErrors()).containsKey("capacity"));
        }
    }

    @Test
    void rejectsEndThatIsNotStrictlyAfterStart() {
        for (Instant badEnd : new Instant[] {START, START.minusSeconds(1)}) {
            assertThatThrownBy(() -> Event.createDraft("Conf", null, "Hall A", START, badEnd, 10))
                    .isInstanceOfSatisfying(InvalidRequestException.class,
                            e -> assertThat(e.getFieldErrors()).containsKey("endsAt"));
        }
    }

    @Test
    void publishesFutureDraftEvent() {
        Event event = Event.createDraft("Conf", null, "Hall A", START, END, 100);

        event.publish(START.minusSeconds(60));

        assertThat(event.getStatus()).isEqualTo(EventStatus.PUBLISHED);
    }

    @Test
    void rejectsPublishingNonDraftOrPastEvent() {
        Event event = Event.createDraft("Conf", null, "Hall A", START, END, 100);

        // Cannot publish if startsAt is at or before now
        assertThatThrownBy(() -> event.publish(START))
                .isInstanceOfSatisfying(ResourceConflictException.class,
                        e -> assertThat(e.getCode()).isEqualTo("EVENT_IN_PAST"));
        assertThatThrownBy(() -> event.publish(START.plusSeconds(10)))
                .isInstanceOfSatisfying(ResourceConflictException.class,
                        e -> assertThat(e.getCode()).isEqualTo("EVENT_IN_PAST"));

        // Publish once succeeds, publishing again fails with 409 conflict
        event.publish(START.minusSeconds(60));
        assertThatThrownBy(() -> event.publish(START.minusSeconds(60)))
                .isInstanceOfSatisfying(ResourceConflictException.class,
                        e -> assertThat(e.getCode()).isEqualTo("INVALID_EVENT_STATE"));
    }
}
