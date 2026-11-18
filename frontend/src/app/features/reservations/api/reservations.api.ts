import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { Page } from '../../events/models/page.model';
import {
  CreateReservationDto,
  ReservationDto,
  ReservationSummaryDto,
} from '../models/reservation.model';

export interface MyReservationsQuery {
  page: number;
  size: number;
  sort?: string;
}

/**
 * Backend access for seat reservations.
 * Note: reservation creation is NEVER automatically retried because request idempotency keys
 * are deferred to a later milestone.
 */
@Injectable({ providedIn: 'root' })
export class ReservationsApi {
  private readonly http = inject(HttpClient);

  listMyReservations(query: MyReservationsQuery): Observable<Page<ReservationSummaryDto>> {
    let params = new HttpParams().set('page', query.page).set('size', query.size);
    if (query.sort) {
      params = params.set('sort', query.sort);
    }
    return this.http.get<Page<ReservationSummaryDto>>('/api/reservations', { params });
  }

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
