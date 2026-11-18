import { ChangeDetectionStrategy, Component, DestroyRef, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSnackBar } from '@angular/material/snack-bar';
import { Router, RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { LocalDateTimePipe } from '../../../../shared/datetime/local-date-time.pipe';
import { userTimeZone } from '../../../../shared/datetime/local-time';
import { toApiProblem } from '../../../../shared/http/api-problem';
import { ReservationsApi } from '../../api/reservations.api';
import { ReservationSummaryDto } from '../../models/reservation.model';

type LookupState =
  | { kind: 'idle' }
  | { kind: 'loading' }
  | { kind: 'loaded'; reservation: ReservationSummaryDto }
  | { kind: 'not-found'; reference: string }
  | { kind: 'error'; message: string };

@Component({
  selector: 'app-reservation-lookup-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    ReactiveFormsModule,
    RouterLink,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatProgressBarModule,
    LocalDateTimePipe,
  ],
  templateUrl: './reservation-lookup.page.html',
  styleUrl: './reservation-lookup.page.scss',
})
export class ReservationLookupPage {
  private readonly api = inject(ReservationsApi);
  private readonly router = inject(Router);
  private readonly snackBar = inject(MatSnackBar);
  private readonly destroyRef = inject(DestroyRef);

  /** Optional route parameter (/reservations/:reference). */
  readonly reference = input<string>();

  protected readonly timeZone = userTimeZone();
  protected readonly state = signal<LookupState>({ kind: 'idle' });
  protected readonly confirmingCancel = signal(false);
  protected readonly cancelling = signal(false);
  protected readonly cancelError = signal<string | null>(null);

  readonly lookupForm = new FormGroup({
    reference: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(32)],
    }),
  });

  ngOnInit(): void {
    const initialRef = this.reference()?.trim();
    if (initialRef) {
      this.lookupForm.controls.reference.setValue(initialRef.toUpperCase());
      this.fetchByReference(initialRef);
    }
  }

  submitLookup(): void {
    const raw = this.lookupForm.controls.reference.value.trim().toUpperCase();
    if (!raw) {
      this.lookupForm.markAllAsTouched();
      return;
    }
    this.lookupForm.controls.reference.setValue(raw);
    void this.router.navigate(['/reservations', raw], { replaceUrl: true });
    this.fetchByReference(raw);
  }

  fetchByReference(ref: string): void {
    const clean = ref.trim().toUpperCase();
    if (!clean) return;

    this.state.set({ kind: 'loading' });
    this.confirmingCancel.set(false);
    this.cancelError.set(null);

    this.api
      .getByReference(clean)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (reservation) => {
          this.state.set({ kind: 'loaded', reservation });
        },
        error: (error: unknown) => {
          const problem = toApiProblem(error);
          this.state.set(
            problem.status === 404
              ? { kind: 'not-found', reference: clean }
              : { kind: 'error', message: problem.message },
          );
        },
      });
  }

  protected isStarted(reservation: ReservationSummaryDto): boolean {
    const ms = new Date(reservation.eventStartsAt).getTime();
    return !Number.isNaN(ms) && ms <= Date.now();
  }

  protected canCancel(reservation: ReservationSummaryDto): boolean {
    return reservation.status === 'CONFIRMED' && !this.isStarted(reservation);
  }

  requestCancelConfirmation(): void {
    const current = this.state();
    if (current.kind !== 'loaded' || !this.canCancel(current.reservation)) {
      return;
    }
    this.cancelError.set(null);
    this.confirmingCancel.set(true);
  }

  dismissCancelConfirmation(): void {
    this.confirmingCancel.set(false);
  }

  confirmCancelReservation(reservation: ReservationSummaryDto): void {
    if (!this.canCancel(reservation) || this.cancelling()) {
      return;
    }

    this.cancelError.set(null);
    this.cancelling.set(true);

    this.api
      .cancel(reservation.reference)
      .pipe(
        finalize(() => this.cancelling.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: (summary) => {
          this.confirmingCancel.set(false);
          this.state.set({ kind: 'loaded', reservation: summary });
          this.snackBar.open(`Reservation ${summary.reference} cancelled.`, 'Dismiss', {
            duration: 4000,
          });
        },
        error: (error: unknown) => {
          this.confirmingCancel.set(false);
          this.cancelError.set(toApiProblem(error).message);
        },
      });
  }
}
