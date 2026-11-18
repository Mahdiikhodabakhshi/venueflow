import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, throwError } from 'rxjs';
import { AuthService } from './auth.service';

export const authErrorInterceptor: HttpInterceptorFn = (request, next) =>
  next(request).pipe(
    catchError((error: unknown) => {
      const isCurrentUserCheck = request.url === '/api/auth/me';
      const isApiRequest = request.url === '/api' || request.url.startsWith('/api/');

      if (isApiRequest && !isCurrentUserCheck && error instanceof HttpErrorResponse && error.status === 401) {
        inject(AuthService).markSessionExpired();
      }

      return throwError(() => error);
    }),
  );
