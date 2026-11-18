import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { catchError, map, of } from 'rxjs';
import { ApplicationRole } from '../shared/model/current-user.model';
import { AuthService } from './auth.service';
import { sanitizeReturnUrl } from './return-url';

export function requireRole(role: ApplicationRole): CanActivateFn {
  return (_route, state) => {
    const auth = inject(AuthService);
    const router = inject(Router);
    const returnUrl = sanitizeReturnUrl(state.url);

    return auth.loadCurrentUser().pipe(
      map((user) => {
        if (user?.roles.includes(role)) {
          return true;
        }
        return router.createUrlTree(['/access-denied'], {
          queryParams: {
            reason: user ? 'role' : 'sign-in',
            returnUrl,
          },
        });
      }),
      catchError(() =>
        of(
          router.createUrlTree(['/access-denied'], {
            queryParams: {
              reason: 'session-error',
              returnUrl,
            },
          }),
        ),
      ),
    );
  };
}
