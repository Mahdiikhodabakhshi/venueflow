import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  CreateReservationDto,
  ReservationDto,
  ReservationSummaryDto,
} from '../models/reservation.model';

/**
 * Backend access for seat reservations.
 * Note: reservation creation is NEVER automatically retried because request idempotency keys
 * are deferred to a later milestone.
 */
@Injectable({ providedIn: 'root' })
export class ReservationsApi {
  private readonly http = inject(HttpClient);

  create(eventId: number, request: CreateReservationDto): Observable<ReservationDto> {
    return this.http.post<ReservationDto>(`/api/events/${eventId}/reservations`, request);
  }

  getByReference(reference: string): Observable<ReservationSummaryDto> {
    const encoded = encodeURIComponent(reference.trim());
    return this.http.get<ReservationSummaryDto>(`/api/reservations/${encoded}`);
  }

  cancel(reference: string): Observable<ReservationSummaryDto> {
    const encoded = encodeURIComponent(reference.trim());
    return this.http.post<ReservationSummaryDto>(`/api/reservations/${encoded}/cancel`, {});
  }
}
