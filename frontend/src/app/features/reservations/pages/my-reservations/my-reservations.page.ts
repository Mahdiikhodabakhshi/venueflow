import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSnackBar } from '@angular/material/snack-bar';
import { Router, RouterLink } from '@angular/router';
import { BehaviorSubject, catchError, finalize, map, of, switchMap, tap } from 'rxjs';
import { LocalDateTimePipe } from '../../../../shared/datetime/local-date-time.pipe';
import { userTimeZone } from '../../../../shared/datetime/local-time';
import { toApiProblem } from '../../../../shared/http/api-problem';
import { Page } from '../../../events/models/page.model';
import { ReservationsApi } from '../../api/reservations.api';
import { ReservationSummaryDto } from '../../models/reservation.model';

@Component({
  selector: 'app-my-reservations-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    ReactiveFormsModule,
    RouterLink,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatPaginatorModule,
    MatProgressBarModule,
    LocalDateTimePipe,
  ],
  templateUrl: './my-reservations.page.html',
  styleUrl: './my-reservations.page.scss',
})
export class MyReservationsPage {
  private readonly api = inject(ReservationsApi);
  private readonly router = inject(Router);
  private readonly snackBar = inject(MatSnackBar);
  private readonly destroyRef = inject(DestroyRef);

  protected readonly timeZone = userTimeZone();
  protected readonly pageSizeOptions = [10, 20, 50];

  protected readonly loading = signal(true);
  protected readonly errorMessage = signal<string | null>(null);
  protected readonly reservations = signal<ReservationSummaryDto[]>([]);
  protected readonly pageIndex = signal(0);
  protected readonly pageSize = signal(10);
  protected readonly totalElements = signal(0);

  protected readonly confirmingReference = signal<string | null>(null);
  protected readonly cancellingReference = signal<string | null>(null);
  protected readonly cancelError = signal<string | null>(null);

  protected readonly pageRangeLabel = computed(() => {
    const count = this.reservations().length;
    if (count === 0) return '0';
    const start = this.pageIndex() * this.pageSize() + 1;
    const end = start + count - 1;
    return `${start}–${end}`;
  });

  readonly lookupForm = new FormGroup({
    reference: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(32)],
    }),
  });

  private readonly reload$ = new BehaviorSubject<void>(undefined);

  constructor() {
    this.reload$
      .pipe(
        tap(() => {
          this.loading.set(true);
          this.errorMessage.set(null);
        }),
        switchMap(() =>
          this.api
            .listMyReservations({
              page: this.pageIndex(),
              size: this.pageSize(),
            })
            .pipe(
              map((page: Page<ReservationSummaryDto>) => ({ kind: 'ok' as const, page })),
              catchError((error: unknown) =>
                of({ kind: 'error' as const, message: toApiProblem(error).message }),
              ),
            ),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe((result) => {
        this.loading.set(false);
        if (result.kind === 'ok') {
          this.reservations.set(result.page.items);
          this.totalElements.set(result.page.totalElements);
        } else {
          this.reservations.set([]);
          this.errorMessage.set(result.message);
        }
      });
  }

  protected onPage(event: PageEvent): void {
    this.pageIndex.set(event.pageIndex);
    this.pageSize.set(event.pageSize);
    this.confirmingReference.set(null);
    this.cancelError.set(null);
    this.reload$.next();
  }

  protected retry(): void {
    this.reload$.next();
  }

  protected submitLookup(): void {
    const raw = this.lookupForm.controls.reference.value.trim().toUpperCase();
    if (!raw) {
      this.lookupForm.markAllAsTouched();
      return;
    }
    void this.router.navigate(['/reservations', raw]);
  }

  protected isStarted(item: ReservationSummaryDto): boolean {
    const ms = new Date(item.eventStartsAt).getTime();
    return !Number.isNaN(ms) && ms <= Date.now();
  }

  protected canCancel(item: ReservationSummaryDto): boolean {
    return item.status === 'CONFIRMED' && !this.isStarted(item);
  }

  protected requestCancel(reference: string): void {
    if (this.cancellingReference()) return;
    this.cancelError.set(null);
    this.confirmingReference.set(reference);
  }

  protected dismissCancel(): void {
    this.confirmingReference.set(null);
  }

  protected confirmCancel(item: ReservationSummaryDto): void {
    if (!this.canCancel(item) || this.cancellingReference()) {
      return;
    }

    this.cancelError.set(null);
    this.cancellingReference.set(item.reference);

    this.api
      .cancel(item.reference)
      .pipe(
        finalize(() => this.cancellingReference.set(null)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: (summary) => {
          this.confirmingReference.set(null);
          this.snackBar.open(`Reservation ${summary.reference} cancelled.`, 'Dismiss', {
            duration: 4000,
          });
          this.reload$.next();
        },
        error: (error: unknown) => {
          this.confirmingReference.set(null);
          this.cancelError.set(toApiProblem(error).message);
          this.reload$.next();
        },
      });
  }
}
