import { TestBed } from '@angular/core/testing';
import { RouterTestingHarness } from '@angular/router/testing';
import { Component } from '@angular/core';
import { Router, provideRouter } from '@angular/router';
import { Capacitor } from '@capacitor/core';
import { environment } from '../../environments/environment';
import { startPage } from '../app.component';
import { leave, onTheWeb, tryWholeApp, webGuard, wholeApp } from './web';

@Component({ standalone: true, template: 'page' })
class PageComponent {}

describe('the app on the web', () => {
  const before = environment.production;
  beforeEach(() => { environment.production = true; tryWholeApp(false); });
  afterEach(() => { environment.production = before; tryWholeApp(false); });

  it('keeps only what somebody may need without a phone', () => {
    for (const path of ['/privacy', '/terms', '/data', '/account', '/admin', '/auth/login-email', '/auth/login-password?x=1', '/auth/password-reset-verify', '/auth/delete-account', '/reminder-off/abc']) expect(onTheWeb(path)).withContext(path).toBe('here');
    for (const path of ['/', '/auth/welcome', '/auth/register-email']) expect(onTheWeb(path)).withContext(path).toBe('product');
    for (const path of ['/tabs/tab1', '/workout', '/squad/group', '/onboarding', '/privacy/x']) expect(onTheWeb(path)).withContext(path).toBe('account');
  });

  it('sends the pages of the app to the account, and signing up to the product page', async () => {
    const left = spyOn(leave, 'to');
    TestBed.configureTestingModule({ providers: [provideRouter([{ path: '', canActivateChild: [webGuard], children: [
      { path: 'account', component: PageComponent }, { path: 'tabs/tab1', component: PageComponent }, { path: 'auth/register-email', component: PageComponent },
    ] }])] });
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/tabs/tab1');
    expect(TestBed.inject(Router).url).toBe('/account');
    await harness.navigateByUrl('/auth/register-email').catch(() => undefined);
    expect(left).toHaveBeenCalledOnceWith('/');
    tryWholeApp(true);
    await harness.navigateByUrl('/tabs/tab1');
    expect(TestBed.inject(Router).url).toBe('/tabs/tab1');
  });

  it('is whole on a phone, and for whoever tries it at /app', () => {
    expect(wholeApp()).toBeFalse();
    spyOn(Capacitor, 'isNativePlatform').and.returnValue(true);
    expect(wholeApp()).toBeTrue();
    expect(startPage('/', false, true)).toBe('/auth/welcome');
    expect(startPage('/admin', false, false)).toBe('/admin');
    expect(startPage('/account', false, true)).toBe('/account');
  });
});
