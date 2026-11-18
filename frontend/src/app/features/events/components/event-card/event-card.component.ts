import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { LocalDateTimePipe } from '../../../../shared/datetime/local-date-time.pipe';
import { EventDto } from '../../models/event.model';
import {
  FALLBACK_EVENT_IMAGE,
  formatAvailabilityBadge,
  formatCompactAvailability,
  isEventBookable,
  isEventSoldOut,
  isEventStarted,
  resolveEventImage,
} from '../../utils/event-visual';
import { EventStatusBadgeComponent } from '../event-status-badge/event-status-badge.component';

@Component({
  selector: 'app-event-card',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, LocalDateTimePipe, EventStatusBadgeComponent],
  templateUrl: './event-card.component.html',
  styleUrl: './event-card.component.scss',
})
export class EventCardComponent {
  readonly event = input.required<EventDto>();
  readonly variant = input<'compact' | 'supporting'>('supporting');

  protected readonly imageFailed = signal(false);

  protected readonly visual = computed(() => resolveEventImage(this.event(), false));
  protected readonly imageSrc = computed(() =>
    this.imageFailed() ? FALLBACK_EVENT_IMAGE : this.visual().src,
  );
  protected readonly bookable = computed(() => isEventBookable(this.event()));
  protected readonly availabilityText = computed(() => formatAvailabilityBadge(this.event()));
  protected readonly compactAvailability = computed(() => formatCompactAvailability(this.event()));

  protected readonly ctaLabel = computed(() => {
    const ev = this.event();
    if (this.bookable()) return 'Book tickets';
    if (ev.status === 'DRAFT') return 'Manage draft';
    if (ev.status !== 'PUBLISHED') return 'View details';
    if (isEventStarted(ev)) return 'Booking closed';
    if (isEventSoldOut(ev)) return 'Sold out · View';
    return 'View details';
  });

  protected onImageError(): void {
    this.imageFailed.set(true);
  }
}
