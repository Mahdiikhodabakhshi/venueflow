import { ChangeDetectionStrategy, Component, inject, OnInit } from '@angular/core';
import { MatMenuModule } from '@angular/material/menu';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { AuthService } from './auth/auth.service';
import { sanitizeReturnUrl } from './auth/return-url';
import { userTimeZone } from './shared/datetime/local-time';
import { CurrentUser } from './shared/model/current-user.model';

@Component({
  selector: 'app-root',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterOutlet, RouterLink, RouterLinkActive, MatMenuModule],
  templateUrl: './app.html',
  styleUrl: './app.scss',
})
export class App implements OnInit {
  protected readonly timeZone = userTimeZone();

  readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  ngOnInit(): void {
    this.loadSession();
  }

  protected loadSession(): void {
    this.auth.loadCurrentUser().subscribe({
      next: (user) => {
        if (user) {
          const target = this.auth.consumeReturnUrl();
          const currentPath = this.router.url.split('?')[0];
          if (target && (currentPath === '/' || currentPath === '/events')) {
            void this.router.navigateByUrl(target);
          }
        }
      },
      error: () => undefined,
    });
  }

  protected retrySession(): void {
    this.auth.loadCurrentUser(true).subscribe({
      next: () => {
        const tree = this.router.parseUrl(this.router.url);
        const returnUrl = tree.queryParams['returnUrl'];
        const currentPath = this.router.url.split('?')[0];
        if (currentPath === '/access-denied' && typeof returnUrl === 'string') {
          void this.router.navigateByUrl(sanitizeReturnUrl(returnUrl));
          return;
        }
        void this.router.navigateByUrl(this.router.url);
      },
      error: () => undefined,
    });
  }

  protected userInitials(user: CurrentUser): string {
    const source = (user.name || user.username || 'U').trim();
    const parts = source.split(/\s+/).filter(Boolean);
    if (parts.length >= 2) {
      return `${parts[0][0]}${parts[1][0]}`.toUpperCase();
    }
    return source.slice(0, 2).toUpperCase();
  }
}
