export const RESERVATION_STATUSES = ['CONFIRMED', 'CANCELLED'] as const;
export type ReservationStatus = (typeof RESERVATION_STATUSES)[number];

export interface CreateReservationDto {
  customerName: string;
  customerEmail: string;
  quantity: number;
}

/** Returned immediately on POST /api/events/{eventId}/reservations (201 Created). */
export interface ReservationDto {
  id: number;
  reference: string;
  eventId: number;
  eventTitle: string;
  venueName: string;
  eventStartsAt: string;
  eventEndsAt: string;
  customerName: string;
  customerEmail: string;
  quantity: number;
  status: ReservationStatus;
  createdAt: string;
  updatedAt: string;
}

/**
 * Returned by unauthenticated GET /api/reservations/{reference} and
 * POST /api/reservations/{reference}/cancel. Excludes customerName and customerEmail.
 */
export interface ReservationSummaryDto {
  reference: string;
  eventId: number;
  eventTitle: string;
  venueName: string;
  eventStartsAt: string;
  eventEndsAt: string;
  quantity: number;
  status: ReservationStatus;
  createdAt: string;
  updatedAt: string;
}
