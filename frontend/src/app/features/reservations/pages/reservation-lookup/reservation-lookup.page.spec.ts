import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { ReservationSummaryDto } from '../../models/reservation.model';
import { ReservationLookupPage } from './reservation-lookup.page';

describe('ReservationLookupPage', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<ReservationLookupPage>;
  let page: ReservationLookupPage;

  const futureStart = new Date(Date.now() + 5 * 24 * 3600 * 1000).toISOString();
  const futureEnd = new Date(Date.now() + 5 * 24 * 3600 * 1000 + 3600 * 1000).toISOString();

  const summary: ReservationSummaryDto = {
    reference: 'VF-LOOKUP1234',
    eventId: 12,
    eventTitle: 'Cloud Native Workshop',
    venueName: 'Auditorium B',
    eventStartsAt: futureStart,
    eventEndsAt: futureEnd,
    quantity: 2,
    status: 'CONFIRMED',
    createdAt: futureStart,
    updatedAt: futureStart,
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(ReservationLookupPage);
    page = fixture.componentInstance;
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  it('looks up an owner-protected reservation summary and supports cancellation with confirmation', () => {
    page.lookupForm.controls.reference.setValue('vf-lookup1234');
    page.submitLookup();

    const getReq = http.expectOne('/api/reservations/VF-LOOKUP1234');
    expect(getReq.request.method).toBe('GET');
    getReq.flush(summary);
    fixture.detectChanges();

    let text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('VF-LOOKUP1234');
    expect(text).toContain('Cloud Native Workshop');
    expect(text).toContain('CONFIRMED');
    expect(text).toContain('protected by your authenticated account ownership');
    expect(text).toContain('Cancel Reservation');

    page.requestCancelConfirmation();
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Yes, Cancel Reservation');

    page.confirmCancelReservation(summary);
    const cancelReq = http.expectOne('/api/reservations/VF-LOOKUP1234/cancel');
    expect(cancelReq.request.method).toBe('POST');
    cancelReq.flush({ ...summary, status: 'CANCELLED' });
    fixture.detectChanges();

    text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('CANCELLED');
    expect(text).not.toContain('Cancel Reservation');
  });

  it('renders not-found state when reference returns 404 (including non-owned reservations)', () => {
    page.lookupForm.controls.reference.setValue('VF-UNKNOWN999');
    page.submitLookup();

    http.expectOne('/api/reservations/VF-UNKNOWN999').flush(
      { detail: 'Not found', status: 404 },
      { status: 404, statusText: 'Not Found' },
    );
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Reservation not found');
    expect(text).toContain('VF-UNKNOWN999');
  });
});
