import { TestBed } from '@angular/core/testing';
import { HttpTestingController } from '@angular/common/http/testing';
import { BillingService, BillingStatus, daysLeft, priceRegion, prices } from './billing.service';

describe('BillingService', () => {
  const base: BillingStatus = {
    pro: true,
    status: 'TRIAL',
    trialEndsAt: null,
    periodEndsAt: null,
    willRenew: null,
    product: null,
    store: null,
    enforced: true,
    freeCoachMessagesPerDay: 3,
    billingId: '7f1c2d4e-0000-4000-8000-000000000000',
  };

  it('treats everything as open until the plan has loaded', () => {
    const billing = TestBed.inject(BillingService);
    expect(billing.pro()).toBeTrue();
    expect(billing.locked()).toBeFalse();
  });

  it('shows upgrade prompts only when the limits apply and the account is free', () => {
    const billing = TestBed.inject(BillingService);
    const http = TestBed.inject(HttpTestingController);
    billing.refresh().subscribe();
    http.expectOne(r => r.url.endsWith('/billing')).flush({ ...base, pro: false, status: 'EXPIRED' });
    expect(billing.locked()).toBeTrue();
    billing.status.set({ ...base, pro: false, status: 'EXPIRED', enforced: false });
    expect(billing.locked()).toBeFalse();
  });

  it('has no checkout while purchases are not open, and manages by the store bought in', () => {
    const billing = TestBed.inject(BillingService);
    billing.status.set({ ...base, store: 'PLAY_STORE' });
    expect(billing.purchaseLink('annual')).toBeNull();
    expect(billing.manageLink()).toContain('play.google.com');
    billing.status.set({ ...base, store: 'STRIPE' });
    expect(billing.manageLink()).toBeNull();
  });

  it('prices in yuan for mainland China and in dollars elsewhere, with the annual saving', () => {
    expect(priceRegion('Asia/Shanghai', ['en-US'])).toBe('cny');
    expect(priceRegion('Asia/Singapore', ['zh-CN'])).toBe('usd');
    expect(priceRegion('America/New_York', ['en-US'])).toBe('usd');
    const [annual, monthly] = prices('cny');
    expect(annual.amount).toBe('¥258');
    expect(annual.savePct).toBe(43);
    expect(monthly.amount).toBe('¥38');
    expect(prices('usd')[0].amount).toBe('$79.99');
    expect(prices('usd')[0].perMonth).toBe('$6.66');
  });

  it('counts trial days up', () => {
    const now = new Date('2026-12-21T12:00:00Z');
    expect(daysLeft('2026-12-28T12:00:00Z', now)).toBe(7);
    expect(daysLeft('2026-12-21T13:00:00Z', now)).toBe(1);
    expect(daysLeft('2026-12-20T12:00:00Z', now)).toBe(0);
  });
});
