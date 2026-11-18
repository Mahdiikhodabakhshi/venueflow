import { ChangeDetectionStrategy, Component, DestroyRef, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import {
  AbstractControl,
  FormControl,
  FormGroup,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSnackBar } from '@angular/material/snack-bar';
import { RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { AuthService } from '../../../../auth/auth.service';
import { LocalDateTimePipe } from '../../../../shared/datetime/local-date-time.pipe';
import { userTimeZone } from '../../../../shared/datetime/local-time';
import { toApiProblem } from '../../../../shared/http/api-problem';
import {
  ReservationDto,
  ReservationStatus,
} from '../../../reservations/models/reservation.model';
import { ReservationsApi } from '../../../reservations/api/reservations.api';
import { EventsApi } from '../../api/events.api';
import { EventStatusBadgeComponent } from '../../components/event-status-badge/event-status-badge.component';
import { EventDto } from '../../models/event.model';
import { FALLBACK_EVENT_IMAGE, resolveEventImage } from '../../utils/event-visual';

type DetailState =
  | { kind: 'loading' }
  | { kind: 'loaded'; event: EventDto }
  | { kind: 'not-found' }
  | { kind: 'error'; message: string };

@Component({
  selector: 'app-event-detail-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    ReactiveFormsModule,
    RouterLink,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatProgressBarModule,
    LocalDateTimePipe,
    EventStatusBadgeComponent,
  ],
  templateUrl: './event-detail.page.html',
  styleUrl: './event-detail.page.scss',
})
export class EventDetailPage {
  private readonly api = inject(EventsApi);
  private readonly reservationsApi = inject(ReservationsApi);
  private readonly snackBar = inject(MatSnackBar);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly auth = inject(AuthService);

  /** Bound from the route parameter (withComponentInputBinding). */
  readonly id = input.required<string>();

  protected readonly state = signal<DetailState>({ kind: 'loading' });
  protected readonly timeZone = userTimeZone();
  protected readonly imageFailed = signal(false);

  /** Publishing state */
  protected readonly publishing = signal(false);
  protected readonly publishError = signal<string | null>(null);

  /** Reservation submission & cancellation state */
  protected readonly reserving = signal(false);
  protected readonly reservationError = signal<string | null>(null);
  protected readonly activeReservation = signal<ReservationDto | null>(null);
  protected readonly confirmingCancel = signal(false);
  protected readonly cancelling = signal(false);
  protected readonly cancelError = signal<string | null>(null);

  readonly reservationForm = new FormGroup({
    customerName: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, noBlank, Validators.maxLength(150)],
    }),
    customerEmail: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, noBlank, trimmedEmail, Validators.maxLength(254)],
    }),
    quantity: new FormControl<number | null>(1, {
      validators: [Validators.required, Validators.min(1), Validators.pattern(/^\d+$/)],
    }),
  });

  ngOnInit(): void {
    this.load();
  }

  protected reservedQuantity(event: EventDto): number {
    return event.reservedQuantity ?? 0;
  }

  protected remainingCapacity(event: EventDto): number {
    if (typeof event.remainingCapacity === 'number') {
      return event.remainingCapacity;
    }
    return Math.max(0, event.capacity - this.reservedQuantity(event));
  }

  protected occupancyPercent(event: EventDto): number {
    if (event.capacity <= 0) return 0;
    return Math.min(100, Math.round((this.reservedQuantity(event) / event.capacity) * 100));
  }

  protected isStarted(event: EventDto): boolean {
    return new Date(event.startsAt).getTime() <= Date.now();
  }

  protected canBook(event: EventDto): boolean {
    return this.auth.hasRole('CUSTOMER')
      && event.status === 'PUBLISHED'
      && !this.isStarted(event)
      && this.remainingCapacity(event) > 0;
  }

  protected formatDuration(startsAt: string, endsAt: string): string {
    const diffMs = new Date(endsAt).getTime() - new Date(startsAt).getTime();
    if (Number.isNaN(diffMs) || diffMs <= 0) return '—';
    const totalMinutes = Math.round(diffMs / 60000);
    const hours = Math.floor(totalMinutes / 60);
    const minutes = totalMinutes % 60;
    return hours > 0 ? `${hours}h ${minutes}m` : `${minutes}m`;
  }

  protected eventImageSrc(event: EventDto): string {
    if (this.imageFailed()) return FALLBACK_EVENT_IMAGE;
    return resolveEventImage(event, true).src;
  }

  protected eventImageAlt(event: EventDto): string {
    return resolveEventImage(event, true).alt;
  }

  protected onImageError(): void {
    this.imageFailed.set(true);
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

  /** Refreshes the displayed event availability snapshot without resetting form state. */
  protected refreshAvailability(eventId: number): void {
    this.api
      .get(eventId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (updated) => {
          this.state.set({ kind: 'loaded', event: updated });
        },
      });
  }

  publishEvent(event: EventDto): void {
    if (!this.auth.hasRole('ADMIN') || event.status !== 'DRAFT' || this.isStarted(event) || this.publishing()) {
      return;
    }
    this.publishError.set(null);
    this.publishing.set(true);

    this.api
      .publish(event.id)
      .pipe(
        finalize(() => this.publishing.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: (published) => {
          this.state.set({ kind: 'loaded', event: published });
          this.snackBar.open('Event published and open for reservations.', 'Dismiss', {
            duration: 4000,
          });
        },
        error: (error: unknown) => {
          const problem = toApiProblem(error);
          this.publishError.set(problem.message);
          this.refreshAvailability(event.id);
        },
      });
  }

  submitReservation(event: EventDto): void {
    if (!this.canBook(event) || this.reserving()) return; // Never automatically retries
    this.reservationError.set(null);

    if (this.reservationForm.invalid) {
      this.reservationForm.markAllAsTouched();
      return;
    }

    const raw = this.reservationForm.getRawValue();
    if (raw.quantity === null) return;

    this.reserving.set(true);
    this.reservationsApi
      .create(event.id, {
        customerName: raw.customerName.trim(),
        customerEmail: raw.customerEmail.trim(),
        quantity: Number(raw.quantity),
      })
      .pipe(
        finalize(() => this.reserving.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: (created) => {
          this.activeReservation.set(created);
          this.confirmingCancel.set(false);
          this.cancelError.set(null);
          this.snackBar.open(`Reservation confirmed (${created.reference}).`, 'Dismiss', {
            duration: 5000,
          });
          this.refreshAvailability(event.id);
        },
        error: (error: unknown) => {
          // Preserve entered customer details (customerName, customerEmail, quantity)
          // and refresh the displayed availability snapshot so the user can adjust quantity.
          const problem = toApiProblem(error);
          this.reservationError.set(problem.message);
          for (const [field, message] of Object.entries(problem.fieldErrors)) {
            this.reservationForm.get(field)?.setErrors({ server: message });
            this.reservationForm.get(field)?.markAsTouched();
          }
          if (problem.remainingCapacity !== null) {
            const current = this.state();
            if (current.kind === 'loaded') {
              const newRemaining = problem.remainingCapacity;
              const newReserved = Math.max(0, current.event.capacity - newRemaining);
              this.state.set({
                kind: 'loaded',
                event: {
                  ...current.event,
                  reservedQuantity: newReserved,
                  remainingCapacity: newRemaining,
                },
              });
            }
          }
          this.refreshAvailability(event.id);
        },
      });
  }

  requestCancelConfirmation(): void {
    const reservation = this.activeReservation();
    const current = this.state();
    if (!this.auth.hasRole('CUSTOMER')
      || !reservation
      || reservation.status !== 'CONFIRMED'
      || current.kind !== 'loaded'
      || this.isStarted(current.event)) {
      return;
    }
    this.cancelError.set(null);
    this.confirmingCancel.set(true);
  }

  dismissCancelConfirmation(): void {
    this.confirmingCancel.set(false);
  }

  confirmCancelReservation(event: EventDto): void {
    const reservation = this.activeReservation();
    if (!this.auth.hasRole('CUSTOMER')
      || !reservation
      || reservation.status !== 'CONFIRMED'
      || this.isStarted(event)
      || this.cancelling()) return;

    this.cancelError.set(null);
    this.cancelling.set(true);

    this.reservationsApi
      .cancel(reservation.reference)
      .pipe(
        finalize(() => this.cancelling.set(false)),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: (summary) => {
          this.confirmingCancel.set(false);
          this.activeReservation.set({
            ...reservation,
            status: summary.status as ReservationStatus,
            updatedAt: summary.updatedAt,
          });
          this.snackBar.open(`Reservation ${summary.reference} cancelled.`, 'Dismiss', {
            duration: 4000,
          });
          this.refreshAvailability(event.id);
        },
        error: (error: unknown) => {
          const problem = toApiProblem(error);
          this.cancelError.set(problem.message);
          this.refreshAvailability(event.id);
        },
      });
  }

  startAnotherReservation(): void {
    this.activeReservation.set(null);
    this.confirmingCancel.set(false);
    this.reservationError.set(null);
    this.cancelError.set(null);
    this.reservationForm.reset({ customerName: '', customerEmail: '', quantity: 1 });
  }
}

function noBlank(control: AbstractControl): ValidationErrors | null {
  const value = control.value as string | null;
  return value && value.trim().length === 0 ? { blank: true } : null;
}

function trimmedEmail(control: AbstractControl): ValidationErrors | null {
  const value = (control.value as string | null)?.trim() ?? '';
  if (!value) return null;
  return Validators.email({ value } as AbstractControl);
}
