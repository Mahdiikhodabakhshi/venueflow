import { Pipe, PipeTransform } from '@angular/core';

/** Formats a UTC ISO string in the user's local time zone and always shows the zone name. */
@Pipe({ name: 'localDateTime' })
export class LocalDateTimePipe implements PipeTransform {
  transform(value: string | null | undefined, zoneName: 'short' | 'long' = 'short'): string {
    if (!value) return '';
    const date = new Date(value);
    if (Number.isNaN(date.getTime())) return value;
    return new Intl.DateTimeFormat(undefined, {
      year: 'numeric',
      month: 'short',
      day: 'numeric',
      hour: '2-digit',
      minute: '2-digit',
      timeZoneName: zoneName,
    }).format(date);
  }
}
