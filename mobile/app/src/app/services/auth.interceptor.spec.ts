import { TestBed } from '@angular/core/testing';
import { HTTP_INTERCEPTORS, HttpClient, provideHttpClient, withInterceptorsFromDi } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { AuthInterceptor } from './auth.interceptor';
import { ProFeature, ProGate } from './billing.service';

describe('AuthInterceptor', () => {
  let http: HttpClient;
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptorsFromDi()),
        provideHttpClientTesting(),
        { provide: HTTP_INTERCEPTORS, useClass: AuthInterceptor, multi: true },
      ],
    });
    http = TestBed.inject(HttpClient);
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => localStorage.removeItem('authenticationToken'));

  it('sends the signed-in user\'s token', () => {
    localStorage.setItem('authenticationToken', 'abc');
    http.get('/api/account').subscribe();
    expect(backend.expectOne('/api/account').request.headers.get('Authorization')).toBe('Bearer abc');
  });

  it('sends no token when signed out', () => {
    localStorage.removeItem('authenticationToken');
    http.get('/api/account').subscribe();
    expect(backend.expectOne('/api/account').request.headers.has('Authorization')).toBeFalse();
  });

  it('opens the paywall when the server asks for Pro, and still fails the request', () => {
    const raised: ProFeature[] = [];
    TestBed.inject(ProGate).required.subscribe(f => raised.push(f));
    let failed = false;
    http.post('/api/plan-repair/apply', {}).subscribe({ error: () => (failed = true) });
    backend.expectOne('/api/plan-repair/apply').flush({ type: 'pro_required', feature: 'repair' }, { status: 402, statusText: 'Payment Required' });
    expect(raised).toEqual(['repair']);
    expect(failed).toBeTrue();
  });

  it('leaves other errors alone', () => {
    const raised: ProFeature[] = [];
    TestBed.inject(ProGate).required.subscribe(f => raised.push(f));
    http.get('/api/x').subscribe({ error: () => undefined });
    backend.expectOne('/api/x').flush({}, { status: 409, statusText: 'Conflict' });
    expect(raised).toEqual([]);
  });
});
