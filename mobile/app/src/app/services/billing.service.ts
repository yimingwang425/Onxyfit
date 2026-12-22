import { Injectable, computed, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, Subject, tap } from 'rxjs';
import { environment } from '../../environments/environment';

/** What the server says about this account's plan. */
export interface BillingStatus {
  /** Pro features are open now: in the trial, paid, or in a grace period after a failed renewal. */
  pro: boolean;
  status: 'TRIAL' | 'ACTIVE' | 'GRACE' | 'EXPIRED';
  trialEndsAt: string | null;
  periodEndsAt: string | null;
  willRenew: boolean | null;
  product: string | null;
  store: string | null;
  /** Whether the free plan's limits apply at all. While they don't, the app shows no upgrade prompts. */
  enforced: boolean;
  freeCoachMessagesPerDay: number;
  /** What the account is known by at the payment provider: random, says nothing about the user. */
  billingId: string;
}

/** The Pro features, as the server names them in a 402. */
export type ProFeature = 'coach' | 'progression' | 'repair' | 'insight' | 'follow_up' | 'order';
export const PRO_FEATURES: ProFeature[] = ['progression', 'repair', 'order', 'insight', 'follow_up', 'coach'];

export type PlanId = 'annual' | 'monthly';

export interface Price {
  plan: PlanId;
  /** "¥258" or "$79.99" */
  amount: string;
  /** What it comes to a month, for the annual plan. */
  perMonth: string | null;
  /** Percent saved against paying monthly for a year, for the annual plan. */
  savePct: number | null;
}

/** List prices: the store's checkout has the final price in the buyer's currency. */
const PRICES = {
  cny: { symbol: '¥', monthly: 38, annual: 258, decimals: 0 },
  usd: { symbol: '$', monthly: 12.99, annual: 79.99, decimals: 2 },
} as const;

const CHINA_ZONES = ['Asia/Shanghai', 'Asia/Chongqing', 'Asia/Harbin', 'Asia/Urumqi', 'Asia/Kashgar'];

/** Mainland China pays in yuan; everyone else sees US dollars. */
export function priceRegion(timeZone: string | undefined, languages: readonly string[]): 'cny' | 'usd' {
  if (timeZone && CHINA_ZONES.includes(timeZone)) return 'cny';
  return languages.some(l => /^zh-(CN|Hans-CN)$/i.test(l)) && !timeZone ? 'cny' : 'usd';
}

export function prices(region: 'cny' | 'usd'): Price[] {
  const p = PRICES[region];
  const fmt = (n: number) => p.symbol + n.toFixed(p.decimals);
  const perMonth = Math.floor((p.annual / 12) * 100) / 100;
  return [
    {
      plan: 'annual',
      amount: fmt(p.annual),
      perMonth: p.symbol + perMonth.toFixed(region === 'cny' ? 1 : 2),
      savePct: Math.round((1 - p.annual / (p.monthly * 12)) * 100),
    },
    { plan: 'monthly', amount: fmt(p.monthly), perMonth: null, savePct: null },
  ];
}

/** Whole days left until an instant, rounded up; 0 once it has passed. */
export function daysLeft(iso: string | null, now: Date = new Date()): number {
  if (!iso) return 0;
  return Math.max(0, Math.ceil((new Date(iso).getTime() - now.getTime()) / 86_400_000));
}

/**
 * Raised when the server answers 402 for a Pro feature. Kept apart from {@link BillingService} so
 * the HTTP interceptor can use it without depending on HttpClient itself.
 */
@Injectable({ providedIn: 'root' })
export class ProGate {
  readonly required = new Subject<ProFeature>();
}

/**
 * The account's plan: loaded on start and after a purchase, read everywhere a Pro feature shows.
 * Until it loads, everything is treated as open: the server enforces the limits either way.
 */
@Injectable({ providedIn: 'root' })
export class BillingService {
  readonly status = signal<BillingStatus | null>(null);
  readonly pro = computed(() => this.status()?.pro ?? true);
  /** Show upgrade prompts: the limits apply and this account is on the free plan. */
  readonly locked = computed(() => !!this.status()?.enforced && !this.status()!.pro);

  constructor(private http: HttpClient) {}

  /** Fetch the plan; the first fetch starts the free trial. */
  refresh(): Observable<BillingStatus> {
    return this.http.get<BillingStatus>(`${environment.apiUrl}/billing`).pipe(tap(s => this.status.set(s)));
  }

  /** The checkout for a plan, or null while purchases are not open yet. */
  purchaseLink(plan: PlanId): string | null {
    const template = environment.purchaseLinks?.[plan];
    const id = this.status()?.billingId;
    if (!template || !id) return null;
    return template.replace('{id}', encodeURIComponent(id));
  }

  /** Where the subscription is managed or cancelled: the store it was bought in. */
  manageLink(): string | null {
    switch (this.status()?.store) {
      case 'APP_STORE':
      case 'MAC_APP_STORE':
        return 'https://apps.apple.com/account/subscriptions';
      case 'PLAY_STORE':
        return 'https://play.google.com/store/account/subscriptions';
      default:
        return null;
    }
  }
}
