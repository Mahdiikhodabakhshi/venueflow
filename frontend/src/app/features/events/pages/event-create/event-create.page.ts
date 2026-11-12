import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import {
  AbstractControl,
  FormControl,
  FormGroup,
  ReactiveFormsModule,
  ValidationErrors,
  ValidatorFn,
  Validators,
} from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSnackBar } from '@angular/material/snack-bar';
import { Router, RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { LocalDateTimePickerComponent } from '../../../../shared/datetime/local-datetime-picker.component';
import { localInputToMillis, localInputToUtcIso, userTimeZone } from '../../../../shared/datetime/local-time';
import { toApiProblem } from '../../../../shared/http/api-problem';
import { EventsApi } from '../../api/events.api';
import { EventStatusBadgeComponent } from '../../components/event-status-badge/event-status-badge.component';

/** Group-level rule: end must be strictly after start (both are local wall-clock inputs). */
export const endAfterStart: ValidatorFn = (group: AbstractControl): ValidationErrors | null => {
  const start = localInputToMillis(group.get('startsAt')?.value as string);
  const end = localInputToMillis(group.get('endsAt')?.value as string);
  return start !== null && end !== null && end <= start ? { endNotAfterStart: true } : null;
};

@Component({
  selector: 'app-event-create-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    ReactiveFormsModule,
    RouterLink,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatProgressBarModule,
    EventStatusBadgeComponent,
    LocalDateTimePickerComponent,
  ],
  templateUrl: './event-create.page.html',
  styleUrl: './event-create.page.scss',
})
export class EventCreatePage {
  private readonly api = inject(EventsApi);
  private readonly router = inject(Router);
  private readonly snackBar = inject(MatSnackBar);

  protected readonly timeZone = userTimeZone();
  protected readonly saving = signal(false);
  protected readonly submitError = signal<string | null>(null);

  readonly form = new FormGroup(
    {
      title: new FormControl('', {
        nonNullable: true,
        validators: [Validators.required, noBlank, Validators.maxLength(150)],
      }),
      description: new FormControl('', {
        nonNullable: true,
        validators: [Validators.maxLength(4000)],
      }),
      venueName: new FormControl('', {
        nonNullable: true,
        validators: [Validators.required, noBlank, Validators.maxLength(200)],
      }),
      startsAt: new FormControl('', { nonNullable: true, validators: [Validators.required] }),
      endsAt: new FormControl('', { nonNullable: true, validators: [Validators.required] }),
      capacity: new FormControl<number | null>(null, {
        validators: [Validators.required, Validators.min(1), Validators.pattern(/^\d+$/)],
      }),
    },
    { validators: [endAfterStart] },
  );

  protected startsAtErrorMessage(): string | null {
    const c = this.form.controls.startsAt;
    if (!(c.touched || c.dirty)) return null;
    if (c.hasError('required')) return 'Start date and time are required.';
    if (c.hasError('server')) return String(c.getError('server'));
    return null;
  }

  protected endsAtErrorMessage(): string | null {
    const c = this.form.controls.endsAt;
    if (!(c.touched || c.dirty)) return null;
    if (c.hasError('required')) return 'End date and time are required.';
    if (this.form.hasError('endNotAfterStart')) return 'The end time must be strictly after the start time.';
    if (c.hasError('server')) return String(c.getError('server'));
    return null;
  }

  protected previewUtcStart(): string {
    return localInputToUtcIso(this.form.controls.startsAt.value) ?? '—';
  }

  protected previewUtcEnd(): string {
    return localInputToUtcIso(this.form.controls.endsAt.value) ?? '—';
  }

  protected previewDuration(): string | null {
    const start = localInputToMillis(this.form.controls.startsAt.value);
    const end = localInputToMillis(this.form.controls.endsAt.value);
    if (start === null || end === null || end <= start) return null;
    const totalMinutes = Math.round((end - start) / 60000);
    const hours = Math.floor(totalMinutes / 60);
    const minutes = totalMinutes % 60;
    return hours > 0 ? `${hours}h ${minutes}m` : `${minutes}m`;
  }

  submit(): void {
    if (this.saving()) return; // guards against double click / Enter key repeat
    this.submitError.set(null);
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    const value = this.form.getRawValue();
    const startsAt = localInputToUtcIso(value.startsAt);
    const endsAt = localInputToUtcIso(value.endsAt);
    if (!startsAt || !endsAt || value.capacity === null) return;

    this.saving.set(true);
    this.api
      .create({
        title: value.title.trim(),
        description: value.description.trim() || null,
        venueName: value.venueName.trim(),
        startsAt,
        endsAt,
        capacity: value.capacity,
      })
      .pipe(finalize(() => this.saving.set(false)))
      .subscribe({
        next: (created) => {
          this.snackBar.open('Event created as draft.', 'Dismiss', { duration: 4000 });
          void this.router.navigate(['/events', created.id]);
        },
        error: (error: unknown) => {
          // The form is left untouched so the user keeps everything they typed.
          const problem = toApiProblem(error);
          this.submitError.set(problem.message);
          for (const [field, message] of Object.entries(problem.fieldErrors)) {
            this.form.get(field)?.setErrors({ server: message });
            this.form.get(field)?.markAsTouched();
          }
          this.snackBar.open('The event could not be saved.', 'Dismiss', { duration: 6000 });
        },
      });
  }
}

function noBlank(control: AbstractControl): ValidationErrors | null {
  const value = control.value as string | null;
  return value && value.trim().length === 0 ? { blank: true } : null;
}
