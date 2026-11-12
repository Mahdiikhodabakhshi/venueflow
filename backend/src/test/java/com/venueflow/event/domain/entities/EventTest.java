package com.venueflow.event.domain.entities;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.venueflow.event.domain.enums.EventStatus;
import com.venueflow.shared.error.InvalidRequestException;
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
}
