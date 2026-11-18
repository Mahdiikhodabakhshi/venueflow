import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { EventDto } from '../../models/event.model';
import { formatAvailabilityBadge, resolveEventImage } from '../../utils/event-visual';
import { DateFilterPreset, EventListPage } from './event-list.page';

const emptyPage = { items: [], page: 0, size: 20, totalElements: 0, totalPages: 0, hasNext: false, hasPrevious: false };

function makeEvent(id: number, overrides: Partial<EventDto> = {}): EventDto {
  const futureStart = new Date(Date.now() + (id + 1) * 24 * 3600 * 1000).toISOString();
  const futureEnd = new Date(Date.now() + (id + 1) * 24 * 3600 * 1000 + 2 * 3600 * 1000).toISOString();
  return {
    id,
    title: `Event ${id}`,
    description: `Description ${id}`,
    venueName: `Venue ${id}`,
    startsAt: futureStart,
    endsAt: futureEnd,
    capacity: 100,
    reservedQuantity: 10,
    remainingCapacity: 90,
    status: 'PUBLISHED',
    createdAt: futureStart,
    updatedAt: futureStart,
    ...overrides,
  };
}

describe('EventListPage', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<EventListPage>;
  let page: EventListPage;
  // protected members are reachable at runtime; tests drive the same handlers the template uses
  type Internals = {
    onPage(e: object): void;
    filters: { patchValue(v: object): void; getRawValue(): { startsFrom: string; startsBefore: string } };
    applyDatePreset(preset: DateFilterPreset): void;
    resetFilters(): void;
  };
  const internals = () => page as unknown as Internals;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(EventListPage);
    page = fixture.componentInstance;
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

  it('renders the complete current API page in Upcoming experiences while picking featured and discovery highlights above', () => {
    const pastIso = new Date(Date.now() - 3600 * 1000).toISOString();
    const pastEndIso = new Date(Date.now() + 3600 * 1000).toISOString();
    const items: EventDto[] = [
      makeEvent(1, { title: 'Draft Opening', status: 'DRAFT' }),
      makeEvent(2, { title: 'Already Started', startsAt: pastIso, endsAt: pastEndIso }),
      makeEvent(3, { title: 'Sold Out Show', capacity: 20, reservedQuantity: 20, remainingCapacity: 0 }),
      makeEvent(4, { title: 'Jazz above the city', venueName: 'Skyline Terrace', remainingCapacity: 24 }),
      makeEvent(5, { title: 'Midnight Beats Live' }),
      makeEvent(6, { title: 'Stand-Up Night' }),
      makeEvent(7, { title: 'Candlelight Quartet' }),
      makeEvent(8, { title: 'Indie Festival' }),
    ];

    http.expectOne('/api/events?page=0&size=20').flush({
      items,
      page: 0,
      size: 20,
      totalElements: 12,
      totalPages: 1,
      hasNext: false,
      hasPrevious: false,
    });
    fixture.detectChanges();

    const featured = page.featuredEvent();
    const discovery = page.discoveryEvents();
    const supporting = page.supportingEvents();

    expect(featured?.id).toBe(4);
    expect(discovery.length).toBe(3);
    expect(discovery.map((e) => e.id)).not.toContain(featured!.id);
    expect(supporting.length).toBe(items.length);
    expect(supporting.map((e) => e.id)).toEqual(items.map((e) => e.id));

    const el = fixture.nativeElement as HTMLElement;
    const upcomingCards = el.querySelectorAll('section[aria-labelledby="upcoming-heading"] app-event-card');
    expect(upcomingCards.length).toBe(8);

    const text = el.textContent ?? '';
    expect(text).toContain('Showing 1–8 of 12 events');
    expect(text).toContain('24 of 100 seats left');
    expect(text).not.toContain('Concept 2');
  });

  it('renders both events in Upcoming experiences when only two events are returned', () => {
    const items: EventDto[] = [
      makeEvent(1, { title: 'Midnight Jazz', venueName: 'Blue Note Hall' }),
      makeEvent(2, { title: 'Roofline Acoustics', venueName: 'Skyline Terrace' }),
    ];

    http.expectOne('/api/events?page=0&size=20').flush({
      items,
      page: 0,
      size: 20,
      totalElements: 2,
      totalPages: 1,
      hasNext: false,
      hasPrevious: false,
    });
    fixture.detectChanges();

    expect(page.featuredEvent()?.id).toBe(1);
    expect(page.discoveryEvents().map((e) => e.id)).toEqual([2]);
    expect(page.supportingEvents().map((e) => e.id)).toEqual([1, 2]);

    const el = fixture.nativeElement as HTMLElement;
    const upcoming = el.querySelector('section[aria-labelledby="upcoming-heading"]') as HTMLElement;
    expect(upcoming).not.toBeNull();
    const cards = upcoming.querySelectorAll('app-event-card');
    expect(cards.length).toBe(2);
    expect(upcoming.textContent).toContain('Midnight Jazz');
    expect(upcoming.textContent).toContain('Roofline Acoustics');
    expect(el.textContent).toContain('Showing 1–2 of 2 events');
    expect(el.textContent).not.toContain('showcased in the spotlight');
    expect(el.textContent).not.toContain('No published events right now');
  });

  it('applies quick date presets and resets filters cleanly', () => {
    http.expectOne('/api/events?page=0&size=20').flush(emptyPage);

    internals().applyDatePreset('week');
    const weekReq = http.expectOne((r) => r.params.has('startsFrom') && r.params.has('startsBefore'));
    weekReq.flush(emptyPage);
    fixture.detectChanges();

    expect(internals().filters.getRawValue().startsFrom).not.toBe('');
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('No events match your filters');
    expect(el.querySelector('section[aria-labelledby="upcoming-heading"]')).toBeNull();

    internals().resetFilters();
    const resetReq = http.expectOne('/api/events?page=0&size=20');
    resetReq.flush(emptyPage);
    expect(internals().filters.getRawValue().startsFrom).toBe('');
  });

  it('renders empty state without upcoming grid when catalog is empty and supports API error retry', () => {
    http.expectOne('/api/events?page=0&size=20').flush(emptyPage);
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    let text = el.textContent ?? '';
    expect(text).toContain('No published events right now');
    expect(el.querySelector('section[aria-labelledby="upcoming-heading"]')).toBeNull();

    (page as unknown as { retry(): void }).retry();
    http.expectOne('/api/events?page=0&size=20').flush(
      { detail: 'Catalog service down' },
      { status: 503, statusText: 'Service Unavailable' },
    );
    fixture.detectChanges();

    text = el.textContent ?? '';
    expect(text).toContain('Unable to load events');
    expect(text).toContain('Try again');
  });

  it('falls back to local SVG asset when an event image fails to load', () => {
    const items = [makeEvent(1, { imageUrl: '/assets/events/missing.jpg', title: 'Fallback Concert' })];
    http.expectOne('/api/events?page=0&size=20').flush({
      items,
      page: 0,
      size: 20,
      totalElements: 1,
      totalPages: 1,
      hasNext: false,
      hasPrevious: false,
    });
    fixture.detectChanges();

    const img = (fixture.nativeElement as HTMLElement).querySelector('img.featured-img') as HTMLImageElement;
    expect(img).not.toBeNull();
    expect(img.getAttribute('src')).toBe('/assets/events/missing.jpg');
    expect(img.getAttribute('alt')).toBe('Fallback Concert at Venue 1');

    img.dispatchEvent(new Event('error'));
    fixture.detectChanges();

    expect(img.getAttribute('src')).toBe('/assets/events/event-fallback.svg');
  });
});

describe('event-visual helpers', () => {
  it('resolves real event images when present, local assets otherwise, and honest availability states', () => {
    const withImage = makeEvent(10, { imageUrl: '/assets/events/event-sunset-terrace.jpg', remainingCapacity: 0 });
    expect(resolveEventImage(withImage).src).toBe('/assets/events/event-sunset-terrace.jpg');
    expect(formatAvailabilityBadge(withImage)).toBe('Sold out');

    const started = makeEvent(11, {
      startsAt: new Date(Date.now() - 1000).toISOString(),
      endsAt: new Date(Date.now() + 3600000).toISOString(),
    });
    expect(formatAvailabilityBadge(started)).toBe('Booking closed');
  });
});
