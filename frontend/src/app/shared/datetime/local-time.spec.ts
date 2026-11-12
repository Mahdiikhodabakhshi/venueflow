import { TestBed } from '@angular/core/testing';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { LocalDateTimePickerComponent } from './local-datetime-picker.component';
import { localInputToUtcIso } from './local-time';

describe('localInputToUtcIso', () => {
  it('treats a datetime-local value as local wall-clock time, not as UTC', () => {
    // Date(y, m, d, h, min) is constructed in the local zone, so this holds in any TZ.
    const expected = new Date(2026, 11, 1, 9, 30).toISOString();

    expect(localInputToUtcIso('2026-12-01T09:30')).toBe(expected);
  });

  it('always yields an ISO string with an explicit UTC designator', () => {
    expect(localInputToUtcIso('2026-12-01T09:30')).toMatch(/Z$/);
  });

  it('returns null for empty or invalid input', () => {
    expect(localInputToUtcIso('')).toBeNull();
    expect(localInputToUtcIso(null)).toBeNull();
    expect(localInputToUtcIso('not a date')).toBeNull();
  });
});

describe('LocalDateTimePickerComponent', () => {
  it('supports selecting a date from the calendar and hours/minutes from the clock', () => {
    TestBed.configureTestingModule({
      imports: [ReactiveFormsModule, LocalDateTimePickerComponent],
    });
    const fixture = TestBed.createComponent(LocalDateTimePickerComponent);
    fixture.componentRef.setInput('label', 'Starts');
    const comp = fixture.componentInstance as unknown as {
      writeValue(v: string): void;
      registerOnChange(fn: (v: string) => void): void;
      onCalendarSelect(d: Date): void;
      selectHour(h: number): void;
      selectMinute(m: number): void;
      activeTab(): 'calendar' | 'clock';
      clockMode(): 'hours' | 'minutes';
    };

    const control = new FormControl('');
    comp.registerOnChange((val: string) => control.setValue(val));
    comp.writeValue('2026-12-01T09:00');
    fixture.detectChanges();

    // Pick Dec 15, 2026 from calendar -> switches automatically to clock hours mode
    comp.onCalendarSelect(new Date(2026, 11, 15));
    expect(comp.activeTab()).toBe('clock');
    expect(comp.clockMode()).toBe('hours');
    expect(control.value).toBe('2026-12-15T09:00');

    // Click hour 14 on the radial clock -> switches to minutes mode
    comp.selectHour(14);
    expect(comp.clockMode()).toBe('minutes');
    expect(control.value).toBe('2026-12-15T14:00');

    // Click minute 45 on the radial clock
    comp.selectMinute(45);
    expect(control.value).toBe('2026-12-15T14:45');
  });
});
