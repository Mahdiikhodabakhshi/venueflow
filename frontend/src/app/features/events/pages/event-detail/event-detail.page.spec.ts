import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../../../auth/auth.service';
import { EventDto } from '../../models/event.model';
import { EventDetailPage } from './event-detail.page';

describe('EventDetailPage', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<EventDetailPage>;
  let page: EventDetailPage;

  const futureStart = new Date(Date.now() + 7 * 24 * 3600 * 1000).toISOString();
  const futureEnd = new Date(Date.now() + 7 * 24 * 3600 * 1000 + 3 * 3600 * 1000).toISOString();

  const makeEvent = (overrides: Partial<EventDto> = {}): EventDto => ({
    id: 7,
    title: 'Architecture Summit',
    description: 'Deep dive into Oracle locking',
    venueName: 'Grand Hall',
    startsAt: futureStart,
    endsAt: futureEnd,
    capacity: 10,
    reservedQuantity: 2,
    remainingCapacity: 8,
    status: 'PUBLISHED',
    createdAt: futureStart,
    updatedAt: futureStart,
    ...overrides,
  });

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(AuthService).loadCurrentUser().subscribe();
    http.expectOne('/api/auth/me').flush({
      issuer: 'http://localhost:8180/realms/venueflow',
      subject: 'staff-customer-1',
      username: 'staff-customer',
      name: 'VenueFlow Admin Customer',
      email: 'admin-customer@example.test',
      roles: ['ADMIN', 'CUSTOMER'],
    });
    fixture = TestBed.createComponent(EventDetailPage);
    fixture.componentRef.setInput('id', '7');
    page = fixture.componentInstance;
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  it('publishes a future DRAFT event and updates status to PUBLISHED', () => {
    const draft = makeEvent({ status: 'DRAFT', reservedQuantity: 0, remainingCapacity: 10 });
    http.expectOne('/api/events/7').flush(draft);
    fixture.detectChanges();

    page.publishEvent(draft);
    page.publishEvent(draft); // duplicate click while in flight is ignored

    const publishReq = http.expectOne('/api/events/7/publish');
    expect(publishReq.request.method).toBe('POST');
    publishReq.flush(makeEvent({ status: 'PUBLISHED', reservedQuantity: 0, remainingCapacity: 10 }));
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Reserve Your Places');
  });

  it('submits a reservation, shows confirmation reference, and refreshes event availability', () => {
    const published = makeEvent();
    http.expectOne('/api/events/7').flush(published);
    fixture.detectChanges();

    page.reservationForm.setValue({
      customerName: '  Alice Rivera  ',
      customerEmail: '  alice@example.com  ',
      quantity: 3,
    });

    page.submitReservation(published);
    page.submitReservation(published); // duplicate click while pending is ignored

    const createReq = http.expectOne('/api/events/7/reservations');
    expect(createReq.request.method).toBe('POST');
    expect(createReq.request.body).toEqual({
      customerName: 'Alice Rivera',
      customerEmail: 'alice@example.com',
      quantity: 3,
    });

    createReq.flush({
      id: 99,
      reference: 'VF-ABCDEFGH23',
      eventId: 7,
      eventTitle: published.title,
      venueName: published.venueName,
      eventStartsAt: published.startsAt,
      eventEndsAt: published.endsAt,
      customerName: 'Alice Rivera',
      customerEmail: 'alice@example.com',
      quantity: 3,
      status: 'CONFIRMED',
      createdAt: futureStart,
      updatedAt: futureStart,
    });

    // Availability snapshot refresh triggered after successful reservation
    http.expectOne('/api/events/7').flush(
      makeEvent({ reservedQuantity: 5, remainingCapacity: 5 }),
    );
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('VF-ABCDEFGH23');
    expect(text).toContain('5 remaining');
  });

  it('preserves entered customer details and refreshes availability on a 409 capacity conflict', () => {
    const published = makeEvent({ reservedQuantity: 6, remainingCapacity: 4 });
    http.expectOne('/api/events/7').flush(published);
    fixture.detectChanges();

    page.reservationForm.setValue({
      customerName: 'Carlos Mendez',
      customerEmail: 'carlos@example.com',
      quantity: 4,
    });

    page.submitReservation(published);

    const createReq = http.expectOne('/api/events/7/reservations');
    createReq.flush(
      {
        title: 'Conflict',
        status: 409,
        detail: 'Requested 4 seat(s), but only 1 seat(s) remain available.',
        code: 'INSUFFICIENT_CAPACITY',
        remainingCapacity: 1,
      },
      { status: 409, statusText: 'Conflict' },
    );

    // Event availability is refreshed automatically without retrying the POST
    http.expectOne('/api/events/7').flush(
      makeEvent({ reservedQuantity: 9, remainingCapacity: 1 }),
    );
    fixture.detectChanges();

    expect(page.reservationForm.getRawValue()).toEqual({
      customerName: 'Carlos Mendez',
      customerEmail: 'carlos@example.com',
      quantity: 4,
    });

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Requested 4 seat(s), but only 1 seat(s) remain available.');
    expect(text).toContain('1 remaining');
  });

  it('cancels an active reservation after confirmation and restores capacity', () => {
    const published = makeEvent({ reservedQuantity: 0, remainingCapacity: 10 });
    http.expectOne('/api/events/7').flush(published);

    page.reservationForm.setValue({
      customerName: 'Dana',
      customerEmail: 'dana@example.com',
      quantity: 2,
    });
    page.submitReservation(published);

    http.expectOne('/api/events/7/reservations').flush({
      id: 101,
      reference: 'VF-CANCEL9999',
      eventId: 7,
      eventTitle: published.title,
      venueName: published.venueName,
      eventStartsAt: published.startsAt,
      eventEndsAt: published.endsAt,
      customerName: 'Dana',
      customerEmail: 'dana@example.com',
      quantity: 2,
      status: 'CONFIRMED',
      createdAt: futureStart,
      updatedAt: futureStart,
    });
    http.expectOne('/api/events/7').flush(
      makeEvent({ reservedQuantity: 2, remainingCapacity: 8 }),
    );

    page.requestCancelConfirmation();
    page.confirmCancelReservation(published);

    const cancelReq = http.expectOne('/api/reservations/VF-CANCEL9999/cancel');
    expect(cancelReq.request.method).toBe('POST');
    cancelReq.flush({
      reference: 'VF-CANCEL9999',
      eventId: 7,
      eventTitle: published.title,
      venueName: published.venueName,
      eventStartsAt: published.startsAt,
      eventEndsAt: published.endsAt,
      quantity: 2,
      status: 'CANCELLED',
      createdAt: futureStart,
      updatedAt: futureStart,
    });

    http.expectOne('/api/events/7').flush(
      makeEvent({ reservedQuantity: 0, remainingCapacity: 10 }),
    );
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('CANCELLED');
    expect(text).toContain('10 remaining');
  });
});
