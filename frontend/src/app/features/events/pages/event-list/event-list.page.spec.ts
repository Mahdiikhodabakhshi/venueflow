import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { EventListPage } from './event-list.page';

const emptyPage = { items: [], page: 0, size: 20, totalElements: 0, totalPages: 0, hasNext: false, hasPrevious: false };

describe('EventListPage', () => {
  let http: HttpTestingController;
  let page: EventListPage;
  // protected members are reachable at runtime; tests drive the same handlers the template uses
  type Internals = { onPage(e: object): void; filters: { patchValue(v: object): void } };
  const internals = () => page as unknown as Internals;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
    page = TestBed.createComponent(EventListPage).componentInstance;
  });

  afterEach(() => http.verify());

  it('loads the first page on start', () => {
    const req = http.expectOne((r) => r.url === '/api/events');
    expect(req.request.params.get('page')).toBe('0');
    expect(req.request.params.get('size')).toBe('20');
    req.flush(emptyPage);
  });

  it('goes back to the first page when a filter changes and sends the filter', () => {
    http.expectOne('/api/events?page=0&size=20').flush(emptyPage);
    internals().onPage({ pageIndex: 3, pageSize: 20 });
    const third = http.expectOne((r) => r.params.get('page') === '3');
    expect(third.request.params.get('size')).toBe('20');
    third.flush(emptyPage);

    internals().filters.patchValue({ status: 'PUBLISHED' });

    const req = http.expectOne((r) => r.params.get('status') === 'PUBLISHED');
    expect(req.request.params.get('page')).toBe('0');
    req.flush(emptyPage);
  });

  it('converts local date filters to UTC instants', () => {
    http.expectOne('/api/events?page=0&size=20').flush(emptyPage);

    internals().filters.patchValue({
      startsFrom: '2026-12-01T09:00',
    });

    const req = http.expectOne((r) => r.params.has('startsFrom'));
    expect(req.request.params.get('startsFrom')).toBe(new Date(2026, 11, 1, 9, 0).toISOString());
    req.flush(emptyPage);
  });

  it('does not query the API for an invalid date range', () => {
    http.expectOne('/api/events?page=0&size=20').flush(emptyPage);

    internals().filters.patchValue({
      startsFrom: '2026-12-02T09:00',
      startsBefore: '2026-12-01T09:00',
    });

    http.expectNone((r) => r.url === '/api/events');
    expect((page as unknown as { rangeError(): string | null }).rangeError()).toContain('later than');
  });
});
