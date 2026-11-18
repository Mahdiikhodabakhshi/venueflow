import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { ReservationSummaryDto } from '../../models/reservation.model';
import { MyReservationsPage } from './my-reservations.page';

describe('MyReservationsPage', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<MyReservationsPage>;
  let page: MyReservationsPage;

  type Internals = {
    onPage(e: object): void;
    retry(): void;
    requestCancel(ref: string): void;
    confirmCancel(item: ReservationSummaryDto): void;
    canCancel(item: ReservationSummaryDto): boolean;
  };
  const internals = () => page as unknown as Internals;

  const futureStart = new Date(Date.now() + 7 * 24 * 3600 * 1000).toISOString();
  const futureEnd = new Date(Date.now() + 7 * 24 * 3600 * 1000 + 2 * 3600 * 1000).toISOString();
  const pastStart = new Date(Date.now() - 3600 * 1000).toISOString();

  const makeSummary = (overrides: Partial<ReservationSummaryDto> = {}): ReservationSummaryDto => ({
    reference: 'VF-ALICE11111',
    eventId: 5,
    eventTitle: 'Jazz above the city',
    venueName: 'Skyline Terrace',
    eventStartsAt: futureStart,
    eventEndsAt: futureEnd,
    quantity: 2,
    status: 'CONFIRMED',
    createdAt: futureStart,
    updatedAt: futureStart,
    ...overrides,
  });

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(MyReservationsPage);
    page = fixture.componentInstance;
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  it('renders loading state then empty state when the user has no reservations', () => {
    expect((fixture.nativeElement as HTMLElement).querySelector('mat-progress-bar')).not.toBeNull();

    const req = http.expectOne('/api/reservations?page=0&size=10');
    req.flush({
      items: [],
      page: 0,
      size: 10,
      totalElements: 0,
      totalPages: 0,
      hasNext: false,
      hasPrevious: false,
    });
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('No reservations yet');
  });

  it('renders reservations, paginates, and enforces cancellation eligibility', () => {
    const confirmedFuture = makeSummary();
    const cancelledFuture = makeSummary({
      reference: 'VF-CANCELLED2',
      status: 'CANCELLED',
    });
    const confirmedStarted = makeSummary({
      reference: 'VF-STARTED333',
      eventStartsAt: pastStart,
    });

    http.expectOne('/api/reservations?page=0&size=10').flush({
      items: [confirmedFuture, cancelledFuture, confirmedStarted],
      page: 0,
      size: 10,
      totalElements: 15,
      totalPages: 2,
      hasNext: true,
      hasPrevious: false,
    });
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('VF-ALICE11111');
    expect(text).toContain('Jazz above the city');
    expect(text).toContain('2 seat(s)');
    expect(text).toContain('Showing 1–3 of 15 reservations');

    expect(internals().canCancel(confirmedFuture)).toBeTrue();
    expect(internals().canCancel(cancelledFuture)).toBeFalse();
    expect(internals().canCancel(confirmedStarted)).toBeFalse();

    internals().onPage({ pageIndex: 1, pageSize: 10 });
    http.expectOne('/api/reservations?page=1&size=10').flush({
      items: [],
      page: 1,
      size: 10,
      totalElements: 15,
      totalPages: 2,
      hasNext: false,
      hasPrevious: true,
    });
  });

  it('cancels an eligible reservation with confirmation and refreshes the list', () => {
    const item = makeSummary();
    http.expectOne('/api/reservations?page=0&size=10').flush({
      items: [item],
      page: 0,
      size: 10,
      totalElements: 1,
      totalPages: 1,
      hasNext: false,
      hasPrevious: false,
    });
    fixture.detectChanges();

    internals().requestCancel(item.reference);
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Yes, Cancel Reservation');

    internals().confirmCancel(item);
    const cancelReq = http.expectOne('/api/reservations/VF-ALICE11111/cancel');
    expect(cancelReq.request.method).toBe('POST');
    cancelReq.flush({ ...item, status: 'CANCELLED' });

    const refreshReq = http.expectOne('/api/reservations?page=0&size=10');
    refreshReq.flush({
      items: [{ ...item, status: 'CANCELLED' }],
      page: 0,
      size: 10,
      totalElements: 1,
      totalPages: 1,
      hasNext: false,
      hasPrevious: false,
    });
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('CANCELLED');
  });

  it('handles API errors recoverably and supports retry', () => {
    http.expectOne('/api/reservations?page=0&size=10').flush(
      { detail: 'Database error' },
      { status: 503, statusText: 'Service Unavailable' },
    );
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Unable to load your reservations');

    internals().retry();
    http.expectOne('/api/reservations?page=0&size=10').flush({
      items: [makeSummary()],
      page: 0,
      size: 10,
      totalElements: 1,
      totalPages: 1,
      hasNext: false,
      hasPrevious: false,
    });
    fixture.detectChanges();

    expect((fixture.nativeElement as HTMLElement).textContent).toContain('VF-ALICE11111');
  });
});
