import { ChangeDetectionStrategy, Component, DestroyRef, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { RouterLink } from '@angular/router';
import { toApiProblem } from '../../../../shared/http/api-problem';
import { LocalDateTimePipe } from '../../../../shared/datetime/local-date-time.pipe';
import { userTimeZone } from '../../../../shared/datetime/local-time';
import { EventsApi } from '../../api/events.api';
import { EventStatusBadgeComponent } from '../../components/event-status-badge/event-status-badge.component';
import { EventDto } from '../../models/event.model';

type DetailState =
  | { kind: 'loading' }
  | { kind: 'loaded'; event: EventDto }
  | { kind: 'not-found' }
  | { kind: 'error'; message: string };

@Component({
  selector: 'app-event-detail-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, MatButtonModule, MatProgressBarModule, LocalDateTimePipe, EventStatusBadgeComponent],
  templateUrl: './event-detail.page.html',
  styleUrl: './event-detail.page.scss',
})
export class EventDetailPage {
  private readonly api = inject(EventsApi);
  private readonly destroyRef = inject(DestroyRef);

  /** Bound from the route parameter (withComponentInputBinding). */
  readonly id = input.required<string>();

  protected readonly state = signal<DetailState>({ kind: 'loading' });
  protected readonly timeZone = userTimeZone();

  ngOnInit(): void {
    this.load();
  }

  protected formatDuration(startsAt: string, endsAt: string): string {
    const diffMs = new Date(endsAt).getTime() - new Date(startsAt).getTime();
    if (Number.isNaN(diffMs) || diffMs <= 0) return '—';
    const totalMinutes = Math.round(diffMs / 60000);
    const hours = Math.floor(totalMinutes / 60);
    const minutes = totalMinutes % 60;
    return hours > 0 ? `${hours}h ${minutes}m` : `${minutes}m`;
  }

  protected load(): void {
    const numericId = Number(this.id());
    if (!Number.isInteger(numericId) || numericId <= 0) {
      this.state.set({ kind: 'not-found' });
      return;
    }
    this.state.set({ kind: 'loading' });
    this.api
      .get(numericId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (event) => this.state.set({ kind: 'loaded', event }),
        error: (error: unknown) => {
          const problem = toApiProblem(error);
          this.state.set(
            problem.status === 404
              ? { kind: 'not-found' }
              : { kind: 'error', message: problem.message },
          );
        },
      });
  }
}
