import { Injectable } from '@angular/core';
import { BehaviorSubject, Observable, of } from 'rxjs';
import { delay, map } from 'rxjs/operators';
import { HttpClient } from '@angular/common/http';
import { I18n } from '../i18n/i18n.service';
import { TERMS_VERSION } from '../legal/legal';
import { environment } from '../../environments/environment';

@Injectable({
  providedIn: 'root'
})
export class RegisterService {
  email$ = new BehaviorSubject<string>('');
  tempToken$ = new BehaviorSubject<string | null>(null);

  tempPassword?: string;

  private useMock = false;

  private API_URL = environment.apiUrl;

  constructor(private http: HttpClient, private i18n: I18n) {}

  setEmail(email: string) { this.email$.next(email); }

  /** Whether registering takes an invitation code at the moment. */
  inviteNeeded(): Observable<boolean> {
    return this.http.get<{ required: boolean }>(`${this.API_URL}/register/invite`).pipe(map(r => !!r?.required));
  }

  sendOtp(email: string, invite = ''): Observable<any> {
    this.setEmail(email);
    if (this.useMock) {
      return of({ message: 'otp_sent', expiresIn: 600 }).pipe(delay(700));
    } else {
      return this.http.post(`${this.API_URL}/register/send-otp`, { email, invite });
    }
  }

  verifyOtp(email: string, otp: string): Observable<any> {
    if (this.useMock) {
      const fake = 'mock-temp-' + Date.now();
      this.tempToken$.next(fake);
      return of({ verified: true, tempToken: fake }).pipe(delay(500));
    } else {
      return this.http.post(`${this.API_URL}/register/verify-otp`, { email, otp });
    }
  }

  completeRegistration(tempToken: string, password: string): Observable<any> {
    if (this.useMock) {
      return of({ success: true, jwt: 'mock-jwt-' + Date.now() }).pipe(delay(700));
    } else {
      const email = this.email$.value;
      const payload = {
        login: email,
        email: email,
        password: password,
        // also the language of the terms they agreed to
        langKey: this.i18n.lang(),
        termsVersion: TERMS_VERSION,
        tempToken: tempToken
      };

      return this.http.post(`${this.API_URL}/register`, payload).pipe(
        map(() => ({ success: true }))
      );
    }
  }

  useRealBackend() {
    this.useMock = false;
  }
}