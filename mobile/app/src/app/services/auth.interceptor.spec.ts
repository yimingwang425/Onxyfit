import { TestBed } from '@angular/core/testing';
import { HTTP_INTERCEPTORS, HttpClient, provideHttpClient, withInterceptorsFromDi } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { AuthInterceptor } from './auth.interceptor';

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
});
