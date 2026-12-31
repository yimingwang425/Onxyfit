import { Injectable, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, Subject, tap } from 'rxjs';
import { PRIVACY_VERSION, TERMS_VERSION } from '../legal/legal';
import { environment } from '../../environments/environment';

export type WeightLossOff = 'AGE' | 'CARE' | 'UNDERWEIGHT';

/** The health notice, and the user's consent to their data going to the AI model provider. */
export interface Safety {
  noticeAt: string | null;
  care: boolean;
  /** The privacy policy under which they agreed to us using their health data. */
  privacyVersion: string | null;
  termsVersion: string | null;
  aiConsentAt: string | null;
  weightLossOff: WeightLossOff | null;
}

/** The youngest the app is for, and the youngest it offers weight loss to. The server enforces both. */
export const MIN_AGE = 16;
export const ADULT_AGE = 18;

/** What the health notice asks about. Which ones apply never leaves the phone, only whether the plan may cut calories. */
export const HEALTH_FLAGS = ['PREGNANT', 'EATING', 'CHRONIC', 'INJURY'] as const;
export type HealthFlag = (typeof HEALTH_FLAGS)[number];

/** With these, a plan must not cut calories. */
export function needsCare(flags: ReadonlySet<HealthFlag>): boolean {
  return flags.has('PREGNANT') || flags.has('EATING');
}

/** Has read the health notice and agreed to the current privacy policy and terms of use: the app waits for all three. */
export function cleared(s: Safety): boolean {
  return !!s.noticeAt && s.privacyVersion === PRIVACY_VERSION && s.termsVersion === TERMS_VERSION;
}

const CLEARED = 'agreed', NOW = `${PRIVACY_VERSION}/${TERMS_VERSION}`;
/** Whoever is signed in on this phone had cleared everything the last time we heard. Signing out forgets it. */
export function knownCleared(): boolean {
  return localStorage.getItem(CLEARED) === NOW;
}
export function forgetCleared(): void {
  localStorage.removeItem(CLEARED);
}

/**
 * Raised when the server turns something down because the user has not agreed to AI processing. Kept
 * apart from SafetyService so the HTTP interceptor can use it without depending on HttpClient.
 */
@Injectable({ providedIn: 'root' })
export class AiConsentGate {
  readonly required = new Subject<void>();
}

@Injectable({ providedIn: 'root' })
export class SafetyService {
  private readonly endpoint = `${environment.apiUrl}/safety`;
  /** null until loaded, or with no profile yet. */
  readonly state = signal<Safety | null>(null);

  constructor(private http: HttpClient) {}

  load(): Observable<Safety | null> {
    return this.http.get<Safety | null>(this.endpoint).pipe(tap(s => this.keep(s)));
  }

  update(change: { care?: boolean; aiConsent?: boolean; healthConsent?: string; terms?: string }): Observable<Safety> {
    return this.http.put<Safety>(this.endpoint, change).pipe(tap(s => this.keep(s)));
  }

  private keep(s: Safety | null) {
    this.state.set(s);
    if (s && cleared(s)) localStorage.setItem(CLEARED, NOW);
    else forgetCleared();
  }
}
