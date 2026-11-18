import { HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { switchMap } from 'rxjs';
import { CsrfService } from './csrf.service';

const SAFE_METHODS = new Set(['GET', 'HEAD', 'OPTIONS', 'TRACE']);

export const csrfInterceptor: HttpInterceptorFn = (request, next) => {
  const isBackendRequest =
    request.url === '/api' || request.url.startsWith('/api/');

  if (!isBackendRequest || SAFE_METHODS.has(request.method)) {
    return next(request);
  }

  return inject(CsrfService)
    .getToken()
    .pipe(
      switchMap(({ headerName, token }) =>
        next(
          request.clone({
            setHeaders: {
              [headerName]: token,
            },
          }),
        ),
      ),
    );
};
