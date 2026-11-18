import { HttpBackend, HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable, shareReplay } from 'rxjs';
import {CsrfTokenResponse} from '../shared/model/csrf-token-response.model';



@Injectable({ providedIn: 'root' })
export class CsrfService {
  // Bypass interceptors to avoid recursion while fetching the token.
  private readonly http = new HttpClient(inject(HttpBackend));

  private tokenRequest?: Observable<CsrfTokenResponse>;

  getToken(): Observable<CsrfTokenResponse> {
    return (this.tokenRequest ??= this.http
      .get<CsrfTokenResponse>('/api/auth/csrf')
      .pipe(
        shareReplay({
          bufferSize: 1,
          refCount: false,
        }),
      ));
  }

  clear(): void {
    this.tokenRequest = undefined;
  }
}
