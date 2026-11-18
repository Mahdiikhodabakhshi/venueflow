import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { computed, inject, Injectable, signal } from '@angular/core';
import { catchError, finalize, Observable, of, shareReplay, tap, throwError } from 'rxjs';
import { CsrfService } from './csrf.service';
import { sanitizeReturnUrl } from './return-url';
import { ApplicationRole, CurrentUser } from '../shared/model/current-user.model';

export type AuthenticationState = 'loading' | 'anonymous' | 'authenticated' | 'error';

const RETURN_URL_STORAGE_KEY = 'venueflow.returnUrl';

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly csrf = inject(CsrfService);

  private readonly userState = signal<CurrentUser | null>(null);
  private readonly stateState = signal<AuthenticationState>('loading');
  private readonly signingOutState = signal(false);
  private readonly logoutErrorState = signal<string | null>(null);
  private readonly sessionNoticeState = signal<string | null>(null);
  private currentUserRequest?: Observable<CurrentUser | null>;
  private lastSessionError: unknown;

  readonly user = this.userState.asReadonly();
  readonly state = this.stateState.asReadonly();
  readonly loaded = computed(() => this.stateState() !== 'loading');
  readonly signingOut = this.signingOutState.asReadonly();
  readonly logoutError = this.logoutErrorState.asReadonly();
  readonly sessionNotice = this.sessionNoticeState.asReadonly();

  loadCurrentUser(force = false): Observable<CurrentUser | null> {
    if (this.currentUserRequest) {
      return this.currentUserRequest;
    }
    if (!force && this.stateState() === 'authenticated') {
      return of(this.userState());
    }
    if (!force && this.stateState() === 'anonymous') {
      return of(null);
    }
    if (!force && this.stateState() === 'error') {
      return throwError(() => this.lastSessionError);
    }

    this.stateState.set('loading');
    this.lastSessionError = undefined;
    const request = this.http.get<CurrentUser>('/api/auth/me').pipe(
      tap((user) => {
        this.userState.set(user);
        this.stateState.set('authenticated');
        this.sessionNoticeState.set(null);
      }),
      catchError((error: HttpErrorResponse) => {
        this.userState.set(null);

        if (error.status === 401) {
          this.stateState.set('anonymous');
          this.csrf.clear();
          return of(null);
        }

        this.lastSessionError = error;
        this.stateState.set('error');
        return throwError(() => error);
      }),
      finalize(() => {
        this.currentUserRequest = undefined;
      }),
      shareReplay({ bufferSize: 1, refCount: false }),
    );
    this.currentUserRequest = request;
    return request;
  }

  hasRole(role: ApplicationRole): boolean {
    return this.userState()?.roles.includes(role) ?? false;
  }

  login(returnUrl?: string | null): void {
    this.sessionNoticeState.set(null);
    this.storeReturnUrl(returnUrl);
    this.navigateTo('/oauth2/authorization/keycloak');
  }

  consumeReturnUrl(): string | null {
    try {
      const raw = sessionStorage.getItem(RETURN_URL_STORAGE_KEY);
      sessionStorage.removeItem(RETURN_URL_STORAGE_KEY);
      if (!raw) {
        return null;
      }
      const safe = sanitizeReturnUrl(raw);
      return safe === '/events' ? null : safe;
    } catch {
      return null;
    }
  }

  markSessionExpired(): void {
    this.userState.set(null);
    this.stateState.set('anonymous');
    this.sessionNoticeState.set('Your session expired. Sign in again before making another request.');
    this.csrf.clear();
  }

  logout(): void {
    if (this.signingOutState()) {
      return;
    }

    this.signingOutState.set(true);
    this.logoutErrorState.set(null);
    this.csrf.clear();
    this.clearStoredReturnUrl();

    this.csrf.getToken().subscribe({
      next: ({ parameterName, token }) => {
        const form = document.createElement('form');
        form.method = 'POST';
        form.action = '/api/auth/logout';
        form.hidden = true;

        const csrfField = document.createElement('input');
        csrfField.type = 'hidden';
        csrfField.name = parameterName;
        csrfField.value = token;
        form.appendChild(csrfField);
        document.body.appendChild(form);
        form.submit();
      },
      error: () => {
        this.signingOutState.set(false);
        this.logoutErrorState.set('Unable to prepare sign out. Please try again.');
      },
    });
  }

  protected navigateTo(url: string): void {
    window.location.assign(url);
  }

  private storeReturnUrl(returnUrl?: string | null): void {
    try {
      if (!returnUrl) {
        sessionStorage.removeItem(RETURN_URL_STORAGE_KEY);
        return;
      }
      const safe = sanitizeReturnUrl(returnUrl);
      if (safe && safe !== '/events') {
        sessionStorage.setItem(RETURN_URL_STORAGE_KEY, safe);
      } else {
        sessionStorage.removeItem(RETURN_URL_STORAGE_KEY);
      }
    } catch {
      // sessionStorage may be unavailable in restricted contexts
    }
  }

  private clearStoredReturnUrl(): void {
    try {
      sessionStorage.removeItem(RETURN_URL_STORAGE_KEY);
    } catch {
      // ignore
    }
  }
}
