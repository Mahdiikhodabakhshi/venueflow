import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { AuthService } from '../auth/auth.service';
import { sanitizeReturnUrl } from '../auth/return-url';

@Component({
  selector: 'app-access-denied-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink],
  template: `
    <section
      class="vf-panel mx-auto max-w-xl space-y-5 p-8 sm:p-10 text-center"
      aria-labelledby="access-denied-heading"
    >
      <h1 id="access-denied-heading" class="text-2xl sm:text-3xl font-extrabold tracking-tight text-white">
        @if (reason() === 'sign-in') {
          Sign in required
        } @else if (reason() === 'session-error') {
          Unable to verify your session
        } @else {
          Access unavailable
        }
      </h1>

      @if (reason() === 'sign-in') {
        <p class="text-sm vf-text-secondary">
          Sign in with an account that has permission to continue to this page.
        </p>
        <div>
          <button type="button" class="vf-btn-primary" (click)="auth.login(returnUrl())">Sign in</button>
        </div>
      } @else if (reason() === 'session-error') {
        <p class="text-sm vf-text-secondary">
          We could not check your authentication session right now. Retry before accessing this page.
        </p>
        <div>
          <button
            type="button"
            class="vf-btn-primary"
            [disabled]="retrying()"
            (click)="retrySession()"
          >
            {{ retrying() ? 'Retrying…' : 'Retry session check' }}
          </button>
        </div>
      } @else {
        <p class="text-sm vf-text-secondary">
          Your current account does not have permission to open this page.
        </p>
      }

      <div class="pt-1">
        <a class="vf-btn-ghost text-sm" routerLink="/events">Return to published events</a>
      </div>
    </section>
  `,
})
export class AccessDeniedPage {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  protected readonly auth = inject(AuthService);

  private readonly queryParams = toSignal(this.route.queryParamMap, {
    initialValue: this.route.snapshot.queryParamMap,
  });

  protected readonly reason = computed(() => this.queryParams().get('reason') ?? 'role');
  protected readonly returnUrl = computed(() => sanitizeReturnUrl(this.queryParams().get('returnUrl')));
  protected readonly retrying = signal(false);

  protected retrySession(): void {
    if (this.retrying()) return;
    this.retrying.set(true);
    this.auth
      .loadCurrentUser(true)
      .pipe(finalize(() => this.retrying.set(false)))
      .subscribe({
        next: () => void this.router.navigateByUrl(this.returnUrl()),
        error: () => undefined,
      });
  }
}
