import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { catchError, map, of, timeout } from 'rxjs';
import { SafetyService, cleared, knownCleared } from '../services/safety.service';

/**
 * Before the app opens: who has not read the health notice, or not agreed to the current terms and privacy policy,
 * does so first. Known on this phone from last time, so only the first time waits for the server. Without an answer
 * the app opens, offline too; the server itself refuses the AI without consent.
 */
export const agreedGuard: CanActivateFn = () => {
  if (knownCleared()) return true;
  const router = inject(Router);
  return inject(SafetyService).load().pipe(
    timeout(8000),
    // no profile yet means nothing to agree to: onboarding asks
    map(s => !s || cleared(s) || router.parseUrl('/agree')),
    catchError(() => of(true))
  );
};
