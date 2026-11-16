import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { CreateEventDto, EventDto, EventListQuery } from '../models/event.model';
import { Page } from '../models/page.model';

/** All backend access for events. Relative URLs: the dev proxy (proxy.conf.json) forwards /api. */
@Injectable({ providedIn: 'root' })
export class EventsApi {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = '/api/events';

  list(query: EventListQuery): Observable<Page<EventDto>> {
    let params = new HttpParams().set('page', query.page).set('size', query.size);
    if (query.status) params = params.set('status', query.status);
    if (query.startsFrom) params = params.set('startsFrom', query.startsFrom);
    if (query.startsBefore) params = params.set('startsBefore', query.startsBefore);
    return this.http.get<Page<EventDto>>(this.baseUrl, { params });
  }

  get(id: number): Observable<EventDto> {
    return this.http.get<EventDto>(`${this.baseUrl}/${id}`);
  }

  create(request: CreateEventDto): Observable<EventDto> {
    return this.http.post<EventDto>(this.baseUrl, request);
  }

  publish(id: number): Observable<EventDto> {
    return this.http.post<EventDto>(`${this.baseUrl}/${id}/publish`, {});
  }
}
