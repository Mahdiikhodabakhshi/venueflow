import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { EventCreatePage } from './event-create.page';

describe('EventCreatePage', () => {
  let http: HttpTestingController;
  let page: EventCreatePage;
  let router: Router;

  const fill = (overrides: Record<string, unknown> = {}) =>
    page.form.setValue({
      title: 'Launch party',
      description: '',
      venueName: 'Hall A',
      startsAt: '2026-12-01T09:00',
      endsAt: '2026-12-01T17:00',
      capacity: 100,
      ...overrides,
    } as never);

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    spyOn(router, 'navigate').and.resolveTo(true);
    page = TestBed.createComponent(EventCreatePage).componentInstance;
  });

  afterEach(() => http.verify());

  it('requires the end to be strictly after the start', () => {
    fill({ endsAt: '2026-12-01T09:00' });
    expect(page.form.hasError('endNotAfterStart')).toBeTrue();

    fill({ endsAt: '2026-12-01T08:00' });
    expect(page.form.hasError('endNotAfterStart')).toBeTrue();

    fill();
    expect(page.form.valid).toBeTrue();
  });

  it('rejects blank text, zero or fractional capacity', () => {
    fill({ title: '   ' });
    expect(page.form.controls.title.invalid).toBeTrue();

    fill({ capacity: 0 });
    expect(page.form.controls.capacity.invalid).toBeTrue();

    fill({ capacity: 2.5 });
    expect(page.form.controls.capacity.invalid).toBeTrue();
  });

  it('does not call the API while the form is invalid', () => {
    fill({ venueName: '' });

    page.submit();

    http.expectNone('/api/events');
    expect(page.form.controls.venueName.touched).toBeTrue();
  });

  it('sends local inputs converted to UTC instants', () => {
    fill({ description: '  ' });

    page.submit();

    const req = http.expectOne('/api/events');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({
      title: 'Launch party',
      description: null,
      venueName: 'Hall A',
      startsAt: new Date(2026, 11, 1, 9, 0).toISOString(),
      endsAt: new Date(2026, 11, 1, 17, 0).toISOString(),
      capacity: 100,
    });
  });

  it('ignores repeated submits while a save is in flight, then navigates on success', () => {
    fill();

    page.submit();
    page.submit();
    page.submit();

    const req = http.expectOne('/api/events'); // exactly one request
    req.flush({ id: 42 });
    expect(router.navigate).toHaveBeenCalledWith(['/events', 42]);
  });

  it('keeps the user input and shows field errors from the server', () => {
    fill();

    page.submit();
    http
      .expectOne('/api/events')
      .flush(
        { detail: 'One or more fields are invalid.', errors: { title: 'Title already used.' } },
        { status: 400, statusText: 'Bad Request' },
      );

    expect(page.form.getRawValue().title).toBe('Launch party');
    expect(page.form.getRawValue().capacity).toBe(100);
    expect(page.form.controls.title.getError('server')).toBe('Title already used.');
    expect(router.navigate).not.toHaveBeenCalled();
  });

  it('keeps the input and allows a retry after a server failure', () => {
    fill();

    page.submit();
    http.expectOne('/api/events').flush({ detail: 'boom' }, { status: 500, statusText: 'Server Error' });

    expect(page.form.getRawValue().title).toBe('Launch party');
    expect(router.navigate).not.toHaveBeenCalled();

    page.submit(); // the saving lock was released
    const retry = http.expectOne('/api/events');
    expect(retry.request.method).toBe('POST');
  });
});