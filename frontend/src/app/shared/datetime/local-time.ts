/**
 * Time policy: the API speaks UTC (ISO-8601 with "Z"). The UI works in the user's local time zone.
 * A <input type="datetime-local"> value such as "2026-12-01T09:00" has NO zone: it means 09:00 on
 * the user's wall clock. `new Date("2026-12-01T09:00")` parses it as local time (ES spec), and
 * toISOString() then yields the correct UTC instant. Never append "Z" to such a value.
 */

/** Converts a datetime-local input value to a UTC ISO string, or null if empty/invalid. */
export function localInputToUtcIso(value: string | null | undefined): string | null {
  if (!value) return null;
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? null : date.toISOString();
}

/** Parses a datetime-local value to epoch millis (local interpretation), or null. */
export function localInputToMillis(value: string | null | undefined): number | null {
  if (!value) return null;
  const millis = new Date(value).getTime();
  return Number.isNaN(millis) ? null : millis;
}

/** The browser's IANA time zone, e.g. "Europe/Madrid". */
export function userTimeZone(): string {
  return Intl.DateTimeFormat().resolvedOptions().timeZone;
}
