import { OverlayContainer } from '@angular/cdk/overlay';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { App } from './app';
import { AuthService } from './auth/auth.service';

describe('App', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<App>;
  let router: Router;
  let overlayContainer: OverlayContainer;

  function openMenu(selector: string): HTMLElement {
    const trigger = (fixture.nativeElement as HTMLElement).querySelector(selector) as HTMLButtonElement;
    expect(trigger).not.toBeNull();
    trigger.click();
    fixture.detectChanges();
    const panel = overlayContainer.getContainerElement().querySelector('.mat-mdc-menu-panel') as HTMLElement;
    expect(panel).not.toBeNull();
    return panel;
  }

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
    router = TestBed.inject(Router);
    overlayContainer = TestBed.inject(OverlayContainer);
    fixture = TestBed.createComponent(App);
    fixture.detectChanges();
  });

  afterEach(() => {
    sessionStorage.clear();
    overlayContainer.ngOnDestroy();
    http.verify();
  });

  it('does not flash unauthorized controls or Sign in while checking session', () => {
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Checking session…');
    expect(text).not.toContain('Sign in');
    expect(text).not.toContain('My reservations');
    expect(text).not.toContain('Create event');
    expect(text).not.toContain('Milestone');

    http.expectOne('/api/auth/me').flush(null, { status: 401, statusText: 'Unauthorized' });
  });

  it('uses desktop and mobile responsive visibility classes without component display overrides', () => {
    http.expectOne('/api/auth/me').flush({
      issuer: 'http://localhost:8180/realms/venueflow',
      subject: 'cust-1',
      username: 'alice.rivera',
      name: 'Alice Rivera',
      email: 'alice@example.com',
      roles: ['CUSTOMER'],
    });
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const desktopNav = el.querySelector('nav[aria-label="Primary navigation"]') as HTMLElement;
    const accountTrigger = el.querySelector('button[aria-label="Account menu"]') as HTMLElement;
    const mobileMenuBtn = el.querySelector('button[aria-label="Open navigation menu"]') as HTMLElement;

    expect(desktopNav).not.toBeNull();
    expect(desktopNav.classList).toContain('hidden');
    expect(desktopNav.classList).toContain('md:flex');

    expect(accountTrigger).not.toBeNull();
    expect(accountTrigger.classList).toContain('hidden');
    expect(accountTrigger.classList).toContain('md:inline-flex');

    expect(mobileMenuBtn).not.toBeNull();
    expect(mobileMenuBtn.classList).toContain('inline-flex');
    expect(mobileMenuBtn.classList).toContain('md:hidden');

    // Verify Tailwind's @layer utilities rules beat component styles at the current viewport width
    const isDesktop = window.matchMedia('(min-width: 768px)').matches;
    expect(getComputedStyle(desktopNav).display === 'none').toBe(!isDesktop);
    expect(getComputedStyle(accountTrigger).display === 'none').toBe(!isDesktop);
    expect(getComputedStyle(mobileMenuBtn).display === 'none').toBe(isDesktop);

    // Ensure component styles do not declare an unlayered `display` on .vf-mobile-menu-btn or .vf-account-trigger
    const conflictingDisplayRules = Array.from(document.styleSheets).flatMap((sheet) =>
      Array.from(sheet.cssRules ?? [])
        .filter((rule): rule is CSSStyleRule => rule instanceof CSSStyleRule)
        .filter(
          (rule) =>
            (rule.selectorText.includes('.vf-mobile-menu-btn') ||
              rule.selectorText.includes('.vf-account-trigger')) &&
            rule.style.display !== '',
        ),
    );
    expect(conflictingDisplayRules.length).toBe(0);
  });

  it('renders anonymous navigation and mobile menu without customer or admin links', () => {
    http.expectOne('/api/auth/me').flush(null, { status: 401, statusText: 'Unauthorized' });
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const desktopText = el.querySelector('nav[aria-label="Primary navigation"]')?.textContent ?? '';
    expect(desktopText).toContain('Discover');
    expect(desktopText).not.toContain('My reservations');
    expect(desktopText).not.toContain('Create event');
    expect(el.textContent).toContain('Sign in');
    expect(el.textContent).not.toContain('Sign out');
    expect(el.textContent).not.toContain('Venues');

    const mobilePanel = openMenu('button[aria-label="Open navigation menu"]');
    const mobileItems = Array.from(mobilePanel.querySelectorAll('[mat-menu-item]')).map((n) =>
      (n.textContent ?? '').trim(),
    );
    expect(mobileItems).toEqual(['Discover', 'Sign in']);
  });

  it('renders CUSTOMER desktop navigation and account menu without duplicating Sign out', () => {
    http.expectOne('/api/auth/me').flush({
      issuer: 'http://localhost:8180/realms/venueflow',
      subject: 'cust-1',
      username: 'alice.rivera',
      name: 'Alice Rivera',
      email: 'alice@example.com',
      roles: ['CUSTOMER'],
    });
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const desktopNav = el.querySelector('nav[aria-label="Primary navigation"]') as HTMLElement;
    const accountTrigger = el.querySelector('button[aria-label="Account menu"]') as HTMLButtonElement;

    expect(desktopNav.textContent).toContain('Discover');
    expect(desktopNav.textContent).toContain('My reservations');
    expect(desktopNav.textContent).not.toContain('Create event');
    expect(accountTrigger).not.toBeNull();
    expect(el.textContent).toContain('Alice Rivera');
    // Sign out lives inside the menus rather than duplicated inline next to the account trigger
    expect(el.textContent).not.toContain('Sign out');

    const accountPanel = openMenu('button[aria-label="Account menu"]');
    expect(accountPanel.textContent).toContain('Alice Rivera');
    expect(accountPanel.textContent).toContain('alice@example.com');
    const accountItems = Array.from(accountPanel.querySelectorAll('[mat-menu-item]')).map((n) =>
      (n.textContent ?? '').trim(),
    );
    expect(accountItems).toEqual(['Sign out']);
  });

  it('retains all permitted CUSTOMER actions inside the mobile navigation menu', () => {
    http.expectOne('/api/auth/me').flush({
      issuer: 'http://localhost:8180/realms/venueflow',
      subject: 'cust-1',
      username: 'alice.rivera',
      name: 'Alice Rivera',
      email: 'alice@example.com',
      roles: ['CUSTOMER'],
    });
    fixture.detectChanges();

    const mobilePanel = openMenu('button[aria-label="Open navigation menu"]');
    expect(mobilePanel.textContent).toContain('Alice Rivera');
    const mobileItems = Array.from(mobilePanel.querySelectorAll('[mat-menu-item]')).map((n) =>
      (n.textContent ?? '').trim(),
    );
    expect(mobileItems).toEqual(['Discover', 'My reservations', 'Sign out']);
  });

  it('renders ADMIN links in both desktop and mobile menus with truncated long account name styling', () => {
    const longName = 'Alexandria Maximillian-Montgomery III Esquire of Venue Operations';
    http.expectOne('/api/auth/me').flush({
      issuer: 'http://localhost:8180/realms/venueflow',
      subject: 'admin-1',
      username: 'elena.admin',
      name: longName,
      email: 'elena.maximillian@venueflow-example.com',
      roles: ['ADMIN'],
    });
    fixture.detectChanges();

    const el = fixture.nativeElement as HTMLElement;
    const desktopNav = el.querySelector('nav[aria-label="Primary navigation"]') as HTMLElement;
    const accountName = el.querySelector('.vf-account-name') as HTMLElement;

    expect(desktopNav.textContent).toContain('Create event');
    expect(desktopNav.textContent).not.toContain('My reservations');
    expect(el.textContent).toContain(longName);
    expect(el.textContent).not.toContain('Sign out');

    const nameStyle = getComputedStyle(accountName);
    expect(nameStyle.overflow).toBe('hidden');
    expect(nameStyle.textOverflow).toBe('ellipsis');
    expect(nameStyle.whiteSpace).toBe('nowrap');

    const mobilePanel = openMenu('button[aria-label="Open navigation menu"]');
    const mobileItems = Array.from(mobilePanel.querySelectorAll('[mat-menu-item]')).map((n) =>
      (n.textContent ?? '').trim(),
    );
    expect(mobileItems).toEqual(['Discover', 'Create event', 'Sign out']);
  });

  it('consumes a stored internal returnUrl after login without leaving stale redirects', () => {
    const navigateSpy = spyOn(router, 'navigateByUrl').and.resolveTo(true);
    sessionStorage.setItem('venueflow.returnUrl', '/reservations');

    http.expectOne('/api/auth/me').flush({
      issuer: 'http://localhost:8180/realms/venueflow',
      subject: 'cust-1',
      username: 'alice.rivera',
      name: 'Alice Rivera',
      email: 'alice@example.com',
      roles: ['CUSTOMER'],
    });

    expect(navigateSpy).toHaveBeenCalledWith('/reservations');
    expect(TestBed.inject(AuthService).consumeReturnUrl()).toBeNull();
  });
});
