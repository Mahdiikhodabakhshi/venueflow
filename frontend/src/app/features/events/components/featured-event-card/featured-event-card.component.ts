import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { LocalDateTimePipe } from '../../../../shared/datetime/local-date-time.pipe';
import { EventDto } from '../../models/event.model';
import {
  FALLBACK_EVENT_IMAGE,
  formatAvailabilityBadge,
  isEventBookable,
  isEventSoldOut,
  isEventStarted,
  resolveEventImage,
} from '../../utils/event-visual';
import { EventStatusBadgeComponent } from '../event-status-badge/event-status-badge.component';

@Component({
  selector: 'app-featured-event-card',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, LocalDateTimePipe, EventStatusBadgeComponent],
  templateUrl: './featured-event-card.component.html',
  styleUrl: './featured-event-card.component.scss',
})
export class FeaturedEventCardComponent {
  readonly event = input.required<EventDto>();
  readonly timeZone = input.required<string>();

  protected readonly imageFailed = signal(false);

  protected readonly visual = computed(() => resolveEventImage(this.event(), true));
  protected readonly imageSrc = computed(() =>
    this.imageFailed() ? FALLBACK_EVENT_IMAGE : this.visual().src,
  );
  protected readonly bookable = computed(() => isEventBookable(this.event()));
  protected readonly availabilityText = computed(() => formatAvailabilityBadge(this.event()));

  protected readonly ctaLabel = computed(() => {
    const ev = this.event();
    if (this.bookable()) return 'Book tickets';
    if (ev.status === 'DRAFT') return 'Manage draft';
    if (ev.status !== 'PUBLISHED') return 'View details';
    if (isEventStarted(ev)) return 'Booking closed';
    if (isEventSoldOut(ev)) return 'Sold out · Details';
    return 'View details';
  });

  protected onImageError(): void {
    this.imageFailed.set(true);
  }
}
