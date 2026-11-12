import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSelectModule } from '@angular/material/select';
import { MatTableModule } from '@angular/material/table';
import { RouterLink } from '@angular/router';
import { BehaviorSubject, catchError, map, of, switchMap, tap } from 'rxjs';
import { LocalDateTimePipe } from '../../../../shared/datetime/local-date-time.pipe';
import { LocalDateTimePickerComponent } from '../../../../shared/datetime/local-datetime-picker.component';
import { localInputToMillis, localInputToUtcIso, userTimeZone } from '../../../../shared/datetime/local-time';
import { toApiProblem } from '../../../../shared/http/api-problem';
import { EventsApi } from '../../api/events.api';
import { EventStatusBadgeComponent } from '../../components/event-status-badge/event-status-badge.component';
import { EVENT_STATUSES, EventDto, EventStatus } from '../../models/event.model';
import { Page } from '../../models/page.model';

@Component({
  selector: 'app-event-list-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    ReactiveFormsModule,
    RouterLink,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatPaginatorModule,
    MatProgressBarModule,
    MatSelectModule,
    MatTableModule,
    LocalDateTimePipe,
    LocalDateTimePickerComponent,
    EventStatusBadgeComponent,
  ],
  templateUrl: './event-list.page.html',
  styleUrl: './event-list.page.scss',
})
export class EventListPage {
  private readonly api = inject(EventsApi);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly statuses = EVENT_STATUSES;
  protected readonly columns = ['title', 'venueName', 'startsAt', 'capacity', 'status'];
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

  protected readonly totalCapacityOnPage = computed(() =>
    this.events().reduce((sum, ev) => sum + ev.capacity, 0),
  );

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

  protected resetFilters(): void {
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
