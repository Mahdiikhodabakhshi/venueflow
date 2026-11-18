export const EVENT_STATUSES = ['DRAFT', 'PUBLISHED', 'CANCELLED', 'COMPLETED'] as const;
export type EventStatus = (typeof EVENT_STATUSES)[number];

/** Mirrors the backend EventDto. Timestamps are ISO-8601 UTC strings (e.g. "2026-12-01T09:00:00Z"). */
export interface EventDto {
  id: number;
  title: string;
  description: string | null;
  venueName: string;
  startsAt: string;
  endsAt: string;
  capacity: number;
  reservedQuantity?: number;
  remainingCapacity?: number;
  imageUrl?: string | null;
  status: EventStatus;
  createdAt: string;
  updatedAt: string;
}

/** Mirrors the backend CreateEventDto. startsAt/endsAt must carry an explicit offset (we send UTC "Z"). */
export interface CreateEventDto {
  title: string;
  description: string | null;
  venueName: string;
  startsAt: string;
  endsAt: string;
  capacity: number;
}

export interface EventListQuery {
  status: EventStatus | null;
  /** ISO instant, inclusive lower bound on startsAt. */
  startsFrom: string | null;
  /** ISO instant, exclusive upper bound on startsAt. */
  startsBefore: string | null;
  page: number;
  size: number;
}
