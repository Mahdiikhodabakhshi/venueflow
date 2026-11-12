import { CdkConnectedOverlay, CdkOverlayOrigin, ConnectedPosition } from '@angular/cdk/overlay';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  forwardRef,
  input,
  signal,
} from '@angular/core';
import { ControlValueAccessor, NG_VALUE_ACCESSOR } from '@angular/forms';
import { provideNativeDateAdapter } from '@angular/material/core';
import { MatDatepickerModule } from '@angular/material/datepicker';

interface ClockNumber {
  value: number;
  label: string;
  x: number;
  y: number;
  inner?: boolean;
}

/**
 * Form-bound local date & time control (`YYYY-MM-DDTHH:mm`).
 * Supports direct typing AND an interactive Calendar + Radial 24h Clock popover
 * appended directly to `document.body` via Angular CDK Overlay.
 */
@Component({
  selector: 'app-local-datetime-picker',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CdkOverlayOrigin, CdkConnectedOverlay, MatDatepickerModule],
  providers: [
    provideNativeDateAdapter(),
    {
      provide: NG_VALUE_ACCESSOR,
      useExisting: forwardRef(() => LocalDateTimePickerComponent),
      multi: true,
    },
  ],
  templateUrl: './local-datetime-picker.component.html',
  styleUrl: './local-datetime-picker.component.scss',
})
export class LocalDateTimePickerComponent implements ControlValueAccessor {
  readonly label = input.required<string>();
  readonly hint = input<string>('');
  readonly required = input<boolean>(false);
  readonly invalid = input<boolean>(false);
  readonly errorMessage = input<string | null>(null);

  /** Connected overlay positions (appended to document.body via CDK OverlayContainer). */
  protected readonly overlayPositions: ConnectedPosition[] = [
    { originX: 'start', originY: 'bottom', overlayX: 'start', overlayY: 'top', offsetY: 6 },
    { originX: 'end', originY: 'bottom', overlayX: 'end', overlayY: 'top', offsetY: 6 },
    { originX: 'start', originY: 'top', overlayX: 'start', overlayY: 'bottom', offsetY: -6 },
  ];

  /** Raw string value in `YYYY-MM-DDTHH:mm` format (or `""` when empty). */
  protected readonly value = signal<string>('');
  protected readonly disabled = signal<boolean>(false);
  protected readonly open = signal<boolean>(false);
  protected readonly activeTab = signal<'calendar' | 'clock'>('calendar');
  protected readonly clockMode = signal<'hours' | 'minutes'>('hours');

  protected readonly selectedDate = signal<Date>(new Date());
  protected readonly selectedHour = signal<number>(9);
  protected readonly selectedMinute = signal<number>(0);

  protected readonly outerHours: ClockNumber[] = Array.from({ length: 12 }, (_, i) => {
    const hour = i === 0 ? 12 : i;
    const angle = (i * 30 - 90) * (Math.PI / 180);
    return {
      value: hour,
      label: String(hour).padStart(2, '0'),
      x: 50 + 38 * Math.cos(angle),
      y: 50 + 38 * Math.sin(angle),
    };
  });

  protected readonly innerHours: ClockNumber[] = Array.from({ length: 12 }, (_, i) => {
    const hour = i === 0 ? 0 : i + 12;
    const angle = (i * 30 - 90) * (Math.PI / 180);
    return {
      value: hour,
      label: String(hour).padStart(2, '0'),
      x: 50 + 24 * Math.cos(angle),
      y: 50 + 24 * Math.sin(angle),
      inner: true,
    };
  });

  protected readonly minuteMarks: ClockNumber[] = Array.from({ length: 12 }, (_, i) => {
    const minute = i * 5;
    const angle = (i * 30 - 90) * (Math.PI / 180);
    return {
      value: minute,
      label: String(minute).padStart(2, '0'),
      x: 50 + 38 * Math.cos(angle),
      y: 50 + 38 * Math.sin(angle),
    };
  });

  protected readonly handAngle = computed(() => {
    if (this.clockMode() === 'hours') {
      return (this.selectedHour() % 12) * 30;
    }
    return this.selectedMinute() * 6;
  });

  protected readonly isInnerHour = computed(() => {
    const h = this.selectedHour();
    return h === 0 || h > 12;
  });

  protected readonly formattedHour = computed(() => String(this.selectedHour()).padStart(2, '0'));
  protected readonly formattedMinute = computed(() =>
    String(this.selectedMinute()).padStart(2, '0'),
  );

  private onChange: (val: string) => void = () => {};
  private onTouched: () => void = () => {};

  writeValue(val: string | null): void {
    const next = val ?? '';
    this.value.set(next);
    this.syncPartsFromValue(next);
  }

  registerOnChange(fn: (val: string) => void): void {
    this.onChange = fn;
  }

  registerOnTouched(fn: () => void): void {
    this.onTouched = fn;
  }

  setDisabledState(isDisabled: boolean): void {
    this.disabled.set(isDisabled);
  }

  protected onManualInput(event: Event): void {
    const next = (event.target as HTMLInputElement).value;
    this.value.set(next);
    this.syncPartsFromValue(next);
    this.onChange(next);
  }

  protected onBlur(): void {
    this.onTouched();
  }

  protected togglePopover(tab: 'calendar' | 'clock'): void {
    if (this.disabled()) return;
    if (this.open() && this.activeTab() === tab) {
      this.closePopover();
      return;
    }
    this.syncPartsFromValue(this.value());
    this.activeTab.set(tab);
    if (tab === 'clock') {
      this.clockMode.set('hours');
    }
    this.open.set(true);
  }

  protected closePopover(): void {
    if (this.open()) {
      this.open.set(false);
      this.onTouched();
    }
  }

  protected onOutsideClick(event: MouseEvent): void {
    const target = event.target as HTMLElement | null;
    if (target && this.originElement?.contains(target)) {
      return;
    }
    this.closePopover();
  }

  private originElement: HTMLElement | null = null;

  protected setOriginRef(el: HTMLElement): void {
    this.originElement = el;
  }

  protected onCalendarSelect(date: Date | null): void {
    if (!date) return;
    this.selectedDate.set(date);
    this.commitParts();
    this.activeTab.set('clock');
    this.clockMode.set('hours');
  }

  protected applyQuickDate(offsetDays: number): void {
    const d = new Date();
    d.setDate(d.getDate() + offsetDays);
    this.selectedDate.set(d);
    this.commitParts();
    this.activeTab.set('clock');
    this.clockMode.set('hours');
  }

  protected selectHour(hour: number): void {
    this.selectedHour.set(hour);
    this.commitParts();
    this.clockMode.set('minutes');
  }

  protected selectMinute(minute: number): void {
    this.selectedMinute.set((minute + 60) % 60);
    this.commitParts();
  }

  protected applyPresetTime(hour: number, minute: number): void {
    this.selectedHour.set(hour);
    this.selectedMinute.set(minute);
    this.commitParts();
  }

  protected clearValue(): void {
    this.value.set('');
    this.onChange('');
    this.closePopover();
  }

  private syncPartsFromValue(raw: string): void {
    if (!raw) {
      const now = new Date();
      this.selectedDate.set(now);
      return;
    }
    const parsed = new Date(raw);
    if (!Number.isNaN(parsed.getTime())) {
      this.selectedDate.set(parsed);
      this.selectedHour.set(parsed.getHours());
      this.selectedMinute.set(parsed.getMinutes());
    }
  }

  private commitParts(): void {
    const d = this.selectedDate();
    const yyyy = d.getFullYear();
    const mm = String(d.getMonth() + 1).padStart(2, '0');
    const dd = String(d.getDate()).padStart(2, '0');
    const hh = String(this.selectedHour()).padStart(2, '0');
    const min = String(this.selectedMinute()).padStart(2, '0');
    const formatted = `${yyyy}-${mm}-${dd}T${hh}:${min}`;
    this.value.set(formatted);
    this.onChange(formatted);
  }
}
