import { TestBed } from '@angular/core/testing';
import { HttpTestingController } from '@angular/common/http/testing';
import { I18n } from '../i18n/i18n.service';
import { OnboardingPage } from '../onboarding/onboarding.page';
import { Safety, needsCare } from '../services/safety.service';
import { SafetyPage } from './safety.page';

const isSafety = (method: string) => (r: { url: string; method: string }) => r.url.endsWith('/safety') && r.method === method;

describe('health notice and AI consent', () => {
  beforeEach(() => TestBed.inject(I18n).set('en'));
  afterEach(() => localStorage.removeItem('lang'));

  function open(state: Safety) {
    const fixture = TestBed.createComponent(SafetyPage);
    const http = TestBed.inject(HttpTestingController);
    fixture.componentInstance.ionViewWillEnter();
    http.expectOne(isSafety('GET')).flush(state);
    fixture.detectChanges();
    return { fixture, page: fixture.componentInstance, http };
  }

  it('spares calories for pregnancy and eating disorders, not for an injury', () => {
    expect(needsCare(new Set(['INJURY', 'CHRONIC']))).toBeFalse();
    expect(needsCare(new Set(['PREGNANT']))).toBeTrue();
    expect(needsCare(new Set(['INJURY', 'EATING']))).toBeTrue();
  });

  it('asks who has not read the notice, and sends only whether calories may be cut', async () => {
    const o = open({ noticeAt: null, care: false, aiConsentAt: null, weightLossOff: null });
    expect(o.page.editing).toBeTrue();
    o.page.flags = new Set(['EATING']);
    const saved = o.page.saveNotice();
    const sent = o.http.expectOne(isSafety('PUT'));
    expect(sent.request.body).toEqual({ care: true });
    sent.flush({ noticeAt: '2026-12-22T00:00:00Z', care: true, aiConsentAt: null, weightLossOff: 'CARE' });
    await saved;
    expect(o.page.noticeRead).toBeTrue();
  });

  it('keeps the AI off when agreeing could not be saved', async () => {
    const o = open({ noticeAt: '2026-12-22T00:00:00Z', care: false, aiConsentAt: null, weightLossOff: null });
    const saved = o.page.setAi(true);
    o.http.expectOne(isSafety('PUT')).flush('', { status: 500, statusText: 'x' });
    await saved;
    expect(o.page.aiOn).toBeFalse();
    expect(o.page.error).not.toBe('');
  });

  it('takes 16 and up at sign-up, and offers no weight loss under 18, in care or below a healthy weight', () => {
    const page = TestBed.createComponent(OnboardingPage).componentInstance;
    Object.assign(page, { imperial: false, sex: 'PROFILE_2', heightCm: 165, weight: 60, goal: 'LOSE', step: 2 });
    page.age = 15;
    expect(page.bodyValid).toBeFalse();
    page.age = 17;
    expect(page.bodyValid).toBeTrue();
    expect(page.weightLossOff).toBe('AGE');
    page.age = 30;
    expect(page.weightLossOff).toBeNull();
    page.weight = 48;
    expect(page.weightLossOff).toBe('UNDERWEIGHT');
    page.weight = 60;
    page.health = new Set(['PREGNANT']);
    page.next();
    expect(page.goal).toBe('MAINTAIN');
  });
});
