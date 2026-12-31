import { inject } from '@angular/core';
import { CanActivateChildFn, Router } from '@angular/router';
import { Capacitor } from '@capacitor/core';
import { environment } from '../../environments/environment';

const TRY_KEY = 'web_app';

/**
 * The app is on the phone. On the web, onyx-fit.app is the product page, and of the app only what somebody may need
 * without a phone at hand is left: the legal texts, their account (the app stores ask for a way to delete it on the
 * web), turning off the reminder email, and the console. /app opens the whole app in this browser, to try a release
 * before it is on a phone. It hides nothing: whoever finds it gets what they would get by installing the app.
 */
const ON_THE_WEB = /^\/(privacy|terms|data|account|admin|app|reminder-off\/.+|auth\/(login-email|login-password|password-reset-.+|delete-account))$/;

export function inPhoneApp(): boolean {
  return Capacitor.isNativePlatform();
}
export function wholeApp(): boolean {
  return inPhoneApp() || !environment.production || localStorage.getItem(TRY_KEY) === '1';
}
export function tryWholeApp(on: boolean): void {
  if (on) localStorage.setItem(TRY_KEY, '1');
  else localStorage.removeItem(TRY_KEY);
}
/** Where a page of the app leads on the web: itself, the product page, or the user's account. */
export function onTheWeb(url: string): 'here' | 'product' | 'account' {
  const path = url.split(/[?#]/)[0];
  if (ON_THE_WEB.test(path)) return 'here';
  return path === '' || path === '/' || /^\/auth\/(welcome|register-.+)$/.test(path) ? 'product' : 'account';
}
export const leave = { to: (path: string): void => window.location.replace(path) };

export const webGuard: CanActivateChildFn = (_route, state) => {
  if (wholeApp()) return true;
  const where = onTheWeb(state.url);
  if (where === 'here') return true;
  if (where === 'account') return inject(Router).parseUrl('/account');
  leave.to('/');
  return false;
};
