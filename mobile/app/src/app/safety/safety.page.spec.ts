import { TestBed } from '@angular/core/testing';
import { HttpTestingController } from '@angular/common/http/testing';
import { I18n } from '../i18n/i18n.service';
import { OnboardingPage } from '../onboarding/onboarding.page';
import { PRIVACY_VERSION, TERMS_VERSION } from '../legal/legal';
import { Safety, SafetyService, cleared, needsCare } from '../services/safety.service';
import { NavController } from '@ionic/angular';
import { Observable, firstValueFrom } from 'rxjs';
import { agreedGuard } from '../guards/agreed.guard';
import { AgreePage } from './agree.page';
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
    const o = open({ noticeAt: null, care: false, privacyVersion: PRIVACY_VERSION, termsVersion: TERMS_VERSION, aiConsentAt: null, weightLossOff: null });
    expect(o.page.editing).toBeTrue();
    o.page.flags = new Set(['EATING']);
    const saved = o.page.saveNotice();
    const sent = o.http.expectOne(isSafety('PUT'));
    expect(sent.request.body).toEqual({ care: true });
    sent.flush({ noticeAt: '2026-12-22T00:00:00Z', care: true, privacyVersion: PRIVACY_VERSION, termsVersion: TERMS_VERSION, aiConsentAt: null, weightLossOff: 'CARE' });
    await saved;
    expect(o.page.noticeRead).toBeTrue();
  });

  it('keeps the AI off when agreeing could not be saved', async () => {
    const o = open({ noticeAt: '2026-12-22T00:00:00Z', care: false, privacyVersion: PRIVACY_VERSION, termsVersion: TERMS_VERSION, aiConsentAt: null, weightLossOff: null });
    o.page.aiAgreed = true;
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

  const READ: Safety = { noticeAt: '2026-12-22T00:00:00Z', care: false, privacyVersion: PRIVACY_VERSION, termsVersion: TERMS_VERSION, aiConsentAt: null, weightLossOff: null };
  const boxes = (el: HTMLElement) => Array.from(el.querySelectorAll<HTMLInputElement>('input[type=checkbox]'));

  it('turns the AI on only after the user ticks the box and presses agree', async () => {
    const o = open(READ);
    const el: HTMLElement = o.fixture.nativeElement;
    const button = el.querySelector<HTMLButtonElement>('.ai .primary')!;
    expect(boxes(el).map(b => b.checked)).toEqual([false]);
    expect(button.disabled).toBeTrue();
    await o.page.setAi(true);
    o.http.expectNone(isSafety('PUT'));

    boxes(el)[0].click();
    o.fixture.detectChanges();
    expect(button.disabled).toBeFalse();
    button.click();
    expect(o.http.expectOne(isSafety('PUT')).request.body).toEqual({ aiConsent: true });
  });

  describe('before the app opens', () => {
    const NEW: Safety = { ...READ, noticeAt: null, privacyVersion: null, termsVersion: null };
    function agree(state: Safety) {
      const safety = TestBed.inject(SafetyService);
      safety.state.set(state);
      const went = spyOn(TestBed.inject(NavController), 'navigateRoot').and.resolveTo(true);
      const fixture = TestBed.createComponent(AgreePage);
      fixture.detectChanges();
      return { page: fixture.componentInstance, el: fixture.nativeElement as HTMLElement, fixture, went, http: TestBed.inject(HttpTestingController) };
    }

    it('asks for everything with one box, empty, and sends it all at once', async () => {
      const o = agree(NEW);
      const [on, off] = Array.from(o.el.querySelectorAll<HTMLButtonElement>('footer button'));
      expect(boxes(o.el).map(b => b.checked)).toEqual([false]);
      expect([on.disabled, off.disabled]).toEqual([true, true]);
      await o.page.enter(true);
      o.http.expectNone(isSafety('PUT'));
      o.el.querySelectorAll<HTMLButtonElement>('app-health-notice button')[1].click();
      boxes(o.el)[0].click();
      o.fixture.detectChanges();
      expect(o.el.textContent).toContain('talk to your doctor');
      expect([on.disabled, off.disabled]).toEqual([false, false]);
      const saved = o.page.enter(false);
      const sent = o.http.expectOne(isSafety('PUT'));
      expect(sent.request.body).toEqual({ care: true, healthConsent: PRIVACY_VERSION, terms: TERMS_VERSION });
      sent.flush({ ...READ, care: true });
      await saved;
      expect(o.went).toHaveBeenCalledOnceWith('/tabs/tab1', { replaceUrl: true });
    });

    it('turns the AI on for who chooses it, and asks nobody twice', async () => {
      const o = agree({ ...NEW, noticeAt: READ.noticeAt, care: true });
      expect(o.el.querySelector('app-health-notice')).toBeNull();
      o.page.agreed = true;
      const saved = o.page.enter(true);
      const sent = o.http.expectOne(isSafety('PUT'));
      expect(sent.request.body).toEqual({ healthConsent: PRIVACY_VERSION, terms: TERMS_VERSION, aiConsent: true });
      sent.flush('', { status: 500, statusText: 'x' });
      await saved;
      expect(o.page.error).not.toBe('');
      expect(o.went).not.toHaveBeenCalled();
    });

    it('has only one way on for who has the AI on already', () => {
      expect(agree({ ...NEW, aiConsentAt: '2026-12-22T00:00:00Z' }).el.querySelectorAll('footer button').length).toBe(1);
    });

    it('comes before the first page of the app, once', async () => {
      const go = () => TestBed.runInInjectionContext(() => agreedGuard({} as never, {} as never));
      const ask = (s: Safety | null) => {
        const answer = firstValueFrom(go() as Observable<unknown>);
        TestBed.inject(HttpTestingController).expectOne(isSafety('GET')).flush(s);
        return answer;
      };
      localStorage.removeItem('agreed');
      expect(cleared({ ...READ, privacyVersion: 'older' })).toBeFalse();
      expect(String(await ask({ ...READ, termsVersion: null }))).toBe('/agree');
      expect(await ask(null)).toBeTrue();
      expect(await ask(READ)).toBeTrue();
      // from now on without asking the server, until the texts change or they sign out
      expect(go()).toBeTrue();
      localStorage.setItem('agreed', 'older/older');
      const offline = firstValueFrom(go() as Observable<unknown>);
      TestBed.inject(HttpTestingController).expectOne(isSafety('GET')).flush('', { status: 500, statusText: 'x' });
      expect(await offline).toBeTrue();
      localStorage.removeItem('agreed');
    });
  });

  it('asks once at the end of onboarding, before anything is sent, with nothing ticked', () => {
    const fixture = TestBed.createComponent(OnboardingPage);
    const page = fixture.componentInstance;
    Object.assign(page, { imperial: false, sex: 'PROFILE_2', age: 30, heightCm: 165, weight: 60, goal: 'MAINTAIN' });
    page.step = page.steps.length - 1;
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(page.current).toBe('ai');
    expect(boxes(el).map(b => b.checked)).toEqual([false]);
    const buttons = [el.querySelector<HTMLButtonElement>('.primary')!, el.querySelector<HTMLButtonElement>('.second')!];
    expect(buttons.map(b => b.disabled)).toEqual([true, true]);
    page.next(true);
    expect(page.saving).toBeFalse();
    boxes(el)[0].click();
    fixture.detectChanges();
    expect(buttons.map(b => b.disabled)).toEqual([false, false]);
  });
});
