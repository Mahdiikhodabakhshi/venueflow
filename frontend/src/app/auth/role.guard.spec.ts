import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, provideRouter, RouterStateSnapshot, UrlTree } from '@angular/router';
import { firstValueFrom, forkJoin, Observable } from 'rxjs';
import { sanitizeReturnUrl } from './return-url';
import { requireRole } from './role.guard';

describe('sanitizeReturnUrl', () => {
  it('allows valid internal paths and rejects external or loop URLs', () => {
    expect(sanitizeReturnUrl('/reservations')).toBe('/reservations');
    expect(sanitizeReturnUrl('/events/42?view=full')).toBe('/events/42?view=full');

    expect(sanitizeReturnUrl('https://evil.example.com/steal')).toBe('/events');
    expect(sanitizeReturnUrl('//evil.example.com/steal')).toBe('/events');
    expect(sanitizeReturnUrl('/\\evil.example.com')).toBe('/events');
    expect(sanitizeReturnUrl('/access-denied?reason=sign-in')).toBe('/events');
    expect(sanitizeReturnUrl('/oauth2/authorization/keycloak')).toBe('/events');
    expect(sanitizeReturnUrl('/api/events')).toBe('/events');
    expect(sanitizeReturnUrl('')).toBe('/events');
  });
});

describe('requireRole guard', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function runGuard(role: 'CUSTOMER' | 'ADMIN', url: string): Observable<boolean | UrlTree> {
    const guard = requireRole(role);
    return TestBed.runInInjectionContext(
      () => guard({} as ActivatedRouteSnapshot, { url } as RouterStateSnapshot) as Observable<boolean | UrlTree>,
    );
  }

  it('waits for session load and redirects anonymous users with sign-in reason and returnUrl', async () => {
    const promise = firstValueFrom(runGuard('CUSTOMER', '/reservations'));

    http.expectOne('/api/auth/me').flush(null, { status: 401, statusText: 'Unauthorized' });

    const result = await promise;
    expect(result instanceof UrlTree).toBeTrue();
    const tree = result as UrlTree;
    expect(tree.root.children['primary'].segments[0].path).toBe('access-denied');
    expect(tree.queryParams['reason']).toBe('sign-in');
    expect(tree.queryParams['returnUrl']).toBe('/reservations');
  });

  it('redirects authenticated users missing the required role to role forbidden state', async () => {
    const promise = firstValueFrom(runGuard('ADMIN', '/events/new'));

    http.expectOne('/api/auth/me').flush({
      issuer: 'http://localhost:8180/realms/venueflow',
      subject: 'cust-1',
      username: 'alice',
      name: 'Alice',
      email: 'alice@example.com',
      roles: ['CUSTOMER'],
    });

    const result = await promise;
    expect(result instanceof UrlTree).toBeTrue();
    const tree = result as UrlTree;
    expect(tree.queryParams['reason']).toBe('role');
    expect(tree.queryParams['returnUrl']).toBe('/events/new');
  });

  it('distinguishes session-check failures from anonymous or forbidden states', async () => {
    const promise = firstValueFrom(runGuard('CUSTOMER', '/reservations/VF-123'));

    http.expectOne('/api/auth/me').flush({ detail: 'Server down' }, { status: 500, statusText: 'Server Error' });

    const result = await promise;
    expect(result instanceof UrlTree).toBeTrue();
    const tree = result as UrlTree;
    expect(tree.queryParams['reason']).toBe('session-error');
    expect(tree.queryParams['returnUrl']).toBe('/reservations/VF-123');
  });

  it('permits matching role and deduplicates concurrent session checks', async () => {
    const promise = firstValueFrom(
      forkJoin([runGuard('ADMIN', '/events/new'), runGuard('CUSTOMER', '/reservations')]),
    );

    const req = http.expectOne('/api/auth/me');
    req.flush({
      issuer: 'http://localhost:8180/realms/venueflow',
      subject: 'both-1',
      username: 'elena',
      name: 'Elena',
      email: 'elena@example.com',
      roles: ['ADMIN', 'CUSTOMER'],
    });

    const results = await promise;
    expect(results).toEqual([true, true]);
  });
});
