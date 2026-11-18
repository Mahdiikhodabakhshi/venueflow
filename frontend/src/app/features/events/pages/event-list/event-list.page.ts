import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { RouterLink } from '@angular/router';
import { BehaviorSubject, catchError, map, of, switchMap, tap } from 'rxjs';
import { AuthService } from '../../../../auth/auth.service';
import { LocalDateTimePickerComponent } from '../../../../shared/datetime/local-datetime-picker.component';
import { localInputToMillis, localInputToUtcIso, userTimeZone } from '../../../../shared/datetime/local-time';
import { toApiProblem } from '../../../../shared/http/api-problem';
import { EventsApi } from '../../api/events.api';
import { EventCardComponent } from '../../components/event-card/event-card.component';
import { FeaturedEventCardComponent } from '../../components/featured-event-card/featured-event-card.component';
import { EVENT_STATUSES, EventDto, EventStatus } from '../../models/event.model';
import { Page } from '../../models/page.model';
import { isEventStarted, remainingSeats } from '../../utils/event-visual';

export type DateFilterPreset = 'all' | 'week' | 'month' | 'custom';

@Component({
  selector: 'app-event-list-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    ReactiveFormsModule,
    RouterLink,
    MatButtonModule,
    MatFormFieldModule,
    MatPaginatorModule,
    MatProgressBarModule,
    MatSelectModule,
    LocalDateTimePickerComponent,
    FeaturedEventCardComponent,
    EventCardComponent,
  ],
  templateUrl: './event-list.page.html',
  styleUrl: './event-list.page.scss',
})
export class EventListPage {
  private readonly api = inject(EventsApi);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly auth = inject(AuthService);

  protected readonly statuses = EVENT_STATUSES;
  protected readonly filterStatuses = computed(() =>
    this.auth.hasRole('ADMIN') ? this.statuses : (['PUBLISHED'] as const),
  );
  protected readonly pageSizeOptions = [10, 20, 50];
  protected readonly timeZone = userTimeZone();

  protected readonly filters = new FormGroup({
    status: new FormControl<EventStatus | null>(null),
    startsFrom: new FormControl<string>('', { nonNullable: true }),
    startsBefore: new FormControl<string>('', { nonNullable: true }),
  });

  protected readonly loading = signal(true);
  protected readonly errorMessage = signal<string | null>(null);
  protected readonly rangeError = signal<string | null>(null);
  protected readonly events = signal<EventDto[]>([]);
  protected readonly pageIndex = signal(0);
  protected readonly pageSize = signal(20);
  protected readonly totalElements = signal(0);
  protected readonly activeFilterCount = signal(0);
  protected readonly activeDatePreset = signal<DateFilterPreset>('all');
  protected readonly showCustomDates = signal(false);

  protected readonly totalCapacityOnPage = computed(() =>
    this.events().reduce((sum, ev) => sum + ev.capacity, 0),
  );

  /**
   * Deterministically picks one featured spotlight event:
   * 1) First upcoming PUBLISHED event with remaining seats,
   * 2) Otherwise first upcoming PUBLISHED event,
   * 3) Otherwise first event on the page (e.g. when Admin views DRAFTs or past events).
   */
  readonly featuredEvent = computed<EventDto | null>(() => {
    const list = this.events();
    if (list.length === 0) return null;
    const nowMs = Date.now();
    const upcomingPublished = list.filter(
      (ev) => ev.status === 'PUBLISHED' && !isEventStarted(ev, nowMs),
    );
    const bookable = upcomingPublished.find((ev) => remainingSeats(ev) > 0);
    return bookable ?? upcomingPublished[0] ?? list[0];
  });

  private readonly nonFeaturedEvents = computed<EventDto[]>(() => {
    const featuredId = this.featuredEvent()?.id;
    return this.events().filter((ev) => ev.id !== featuredId);
  });

  /** Up to 3 compact rows in the right-hand Discovery Panel without duplicating the featured event. */
  readonly discoveryEvents = computed<EventDto[]>(() => {
    return this.nonFeaturedEvents().slice(0, 3);
  });

  /** Complete current API page rendered in the Upcoming experiences catalog. */
  readonly supportingEvents = computed<EventDto[]>(() => {
    return this.events();
  });

  protected readonly pageRangeLabel = computed(() => {
    const count = this.events().length;
    if (count === 0) return '0';
    const start = this.pageIndex() * this.pageSize() + 1;
    const end = start + count - 1;
    return `${start}–${end}`;
  });

  private readonly reload$ = new BehaviorSubject<void>(undefined);

  constructor() {
    this.reload$
      .pipe(
        tap(() => {
          this.errorMessage.set(null);
        }),
        switchMap(() => this.request()),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe((result) => {
        this.loading.set(false);
        if (result.kind === 'ok') {
          this.events.set(result.page.items);
          this.totalElements.set(result.page.totalElements);
        } else if (result.kind === 'error') {
          this.events.set([]);
          this.errorMessage.set(result.message);
        }
      });

    this.filters.valueChanges.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((val) => {
      let count = 0;
      if (val.status) count++;
      if (val.startsFrom) count++;
      if (val.startsBefore) count++;
      this.activeFilterCount.set(count);
      this.pageIndex.set(0); // a new filter always restarts from the first page
      this.reload$.next();
    });
  }

  protected onPage(event: PageEvent): void {
    this.pageIndex.set(event.pageIndex);
    this.pageSize.set(event.pageSize);
    this.reload$.next();
  }

  protected applyDatePreset(preset: DateFilterPreset): void {
    if (preset === 'custom') {
      this.activeDatePreset.set('custom');
      this.showCustomDates.update((v) => !v);
      return;
    }

    this.showCustomDates.set(false);
    this.activeDatePreset.set(preset);

    if (preset === 'all') {
      this.filters.patchValue({ startsFrom: '', startsBefore: '' });
      return;
    }

    const start = new Date();
    const end = new Date(start.getTime());
    end.setDate(end.getDate() + (preset === 'week' ? 7 : 30));
    this.filters.patchValue({
      startsFrom: formatLocalDateTimeInput(start),
      startsBefore: formatLocalDateTimeInput(end),
    });
  }

  protected onCustomDateInteraction(): void {
    this.activeDatePreset.set('custom');
  }

  protected resetFilters(): void {
    this.activeDatePreset.set('all');
    this.showCustomDates.set(false);
    this.filters.reset({ status: null, startsFrom: '', startsBefore: '' });
  }

  protected retry(): void {
    this.reload$.next();
  }

  private request() {
    const { status, startsFrom, startsBefore } = this.filters.getRawValue();
    const from = localInputToMillis(startsFrom);
    const before = localInputToMillis(startsBefore);

    if (from !== null && before !== null && from >= before) {
      this.rangeError.set('"Starts before" must be later than "Starts from".');
      return of({ kind: 'skipped' as const });
    }
    this.rangeError.set(null);
    this.loading.set(true);

    return this.api
      .list({
        status,
        startsFrom: localInputToUtcIso(startsFrom),
        startsBefore: localInputToUtcIso(startsBefore),
        page: this.pageIndex(),
        size: this.pageSize(),
      })
      .pipe(
        map((page: Page<EventDto>) => ({ kind: 'ok' as const, page })),
        catchError((error: unknown) =>
          of({ kind: 'error' as const, message: toApiProblem(error).message }),
        ),
      );
  }
}

function formatLocalDateTimeInput(date: Date): string {
  const yyyy = date.getFullYear();
  const mm = String(date.getMonth() + 1).padStart(2, '0');
  const dd = String(date.getDate()).padStart(2, '0');
  const hh = String(date.getHours()).padStart(2, '0');
  const min = String(date.getMinutes()).padStart(2, '0');
  return `${yyyy}-${mm}-${dd}T${hh}:${min}`;
}
