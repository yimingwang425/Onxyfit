import { Injectable } from '@angular/core';
import { HttpErrorResponse, HttpEvent, HttpHandler, HttpInterceptor, HttpRequest } from '@angular/common/http';
import { Observable, catchError, throwError } from 'rxjs';
import { ProFeature, ProGate } from './billing.service';
import { AiConsentGate } from './safety.service';

/**
 * Signs requests in, and turns the server's 402 for a Pro feature into the paywall (the request
 * still fails, so the page that made it can stop its spinner). Likewise a 403 for something that needs
 * the AI while the user has not agreed to it.
 */
@Injectable()
export class AuthInterceptor implements HttpInterceptor {
  constructor(private gate: ProGate, private consent: AiConsentGate) {}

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
        if (e instanceof HttpErrorResponse && e.status === 403 && e.error?.type === 'ai_consent_required') {
          this.consent.required.next();
        }
        return throwError(() => e);
      })
    );
  }
}
