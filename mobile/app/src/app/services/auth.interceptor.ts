import { Injectable } from '@angular/core';
import { HttpErrorResponse, HttpEvent, HttpHandler, HttpInterceptor, HttpRequest } from '@angular/common/http';
import { Observable, catchError, throwError } from 'rxjs';
import { ProFeature, ProGate } from './billing.service';

/**
 * Signs requests in, and turns the server's 402 for a Pro feature into the paywall (the request
 * still fails, so the page that made it can stop its spinner).
 */
@Injectable()
export class AuthInterceptor implements HttpInterceptor {
  constructor(private gate: ProGate) {}

  intercept(request: HttpRequest<unknown>, next: HttpHandler): Observable<HttpEvent<unknown>> {
    const token = localStorage.getItem('authenticationToken');

    if (token) {
      request = request.clone({
        setHeaders: {
          Authorization: `Bearer ${token}`
        }
      });
    }

    return next.handle(request).pipe(
      catchError((e: unknown) => {
        if (e instanceof HttpErrorResponse && e.status === 402 && e.error?.type === 'pro_required') {
          this.gate.required.next(e.error.feature as ProFeature);
        }
        return throwError(() => e);
      })
    );
  }
}
