import { TestBed } from '@angular/core/testing';
import { HttpTestingController } from '@angular/common/http/testing';
import { EN } from '../i18n/en';
import { ZH } from '../i18n/zh';
import { I18n } from '../i18n/i18n.service';
import { ReviewView } from '../services/review.service';
import { ReviewPage } from './review.page';
import { ReviewText } from './review-text';

const NUMBERS = { planned: 4, trained: 3, foodDays: 5, avgKcal: 2210, avgTargetKcal: 2000, avgProteinG: 120, avgTargetProteinG: 140, weighIns: 4 };
const VIEW: ReviewView = {
  available: true,
  weekStart: '2026-12-20',
  review: {
    from: '2026-12-13', to: '2026-12-19', verdict: 'stalled', cause: 'ate_over', weeklyChangeKg: 0.04, weighInsNeeded: 0, week: NUMBERS, before: null,
    findings: [
      { code: 'lifts_up', good: true, params: { up: 2, tracked: 4 } },
      { code: 'missed_weekday', good: false, params: { day: 5, missed: 4, planned: 6, otherDone: 15, otherPlanned: 18 } },
      { code: 'weekend_over', good: false, params: { weekend: 640, weekday: -30, weekendDays: 8, weekdays: 20 } },
    ],
    options: [{ kind: 'weekend', target: 1 }, { kind: 'sessions', target: 4 }],
    last: { kind: 'weigh', target: 3, done: 4 },
  },
  days: Array.from({ length: 7 }, (_, i) => ({ date: `2026-12-${13 + i}`, planned: i % 2 === 1, trained: i === 1, food: i < 5, weighed: false })),
  plan: { kcalBefore: 2000, kcalNow: 1900, sessionsBefore: 4, sessionsNow: 4, reasons: [] },
  focus: null,
  link: null,
  linkOpen: false,
};

describe('weekly review', () => {
  beforeEach(() => TestBed.inject(I18n).set('en'));
  afterEach(() => localStorage.removeItem('lang'));

  function open(view: ReviewView) {
    const fixture = TestBed.createComponent(ReviewPage);
    const http = TestBed.inject(HttpTestingController);
    fixture.componentInstance.ionViewWillEnter();
    http.expectOne(r => r.url.endsWith('/training/today') || r.url.includes('/training/')).flush('', { status: 500, statusText: 'x' });
    http.expectOne(r => r.url.endsWith('/review')).flush(view);
    fixture.detectChanges();
    const shown = () => {
      fixture.detectChanges();
      return (fixture.nativeElement as HTMLElement).textContent ?? '';
    };
    return { page: fixture.componentInstance, http, shown };
  }

  it('puts the engine\'s codes into words', () => {
    const { shown } = open(VIEW);
    for (const text of ["Your weight isn't moving yet", 'ate more than planned', 'Friday is the workout you miss most: 4 of 6', 'about 640 kcal over target; weekdays are on target', "Last week's focus, done: Weigh in 3 times", '2,000 → 1,900 kcal']) {
      expect(shown()).toContain(text);
    }
  });

  it('chooses a focus, shows how far it is, and lets it go again', () => {
    const { page, http, shown } = open(VIEW);
    page.choose({ kind: 'sessions', target: 4 });
    const put = http.expectOne(r => r.url.endsWith('/review/focus'));
    expect(put.request.body.kind).toBe('sessions');
    put.flush({ ...VIEW, focus: { kind: 'sessions', target: 4, done: 1 } });
    expect(shown()).toContain('1/4');
    page.choose({ kind: 'sessions', target: 4 });
    const cleared = http.expectOne(r => r.url.endsWith('/review/focus'));
    expect(cleared.request.body.kind).toBeNull();
    cleared.flush('', { status: 500, statusText: 'x' });
    expect(page.saveFailed).toBeTrue();
    expect(page.chosen({ kind: 'sessions', target: 4 })).toBeTrue();
  });

  it('keeps the target agreed on when the options have moved on', () => {
    const { page } = open({ ...VIEW, focus: { kind: 'protein', target: 3, done: 2 } });
    expect(page.options.map(o => o.kind)).toEqual(['protein', 'weekend', 'sessions']);
    expect(page.shown({ kind: 'protein', target: 5 }).target).toBe(3);
  });

  it('asks for a note only when there is something to ask, and marks it as picked by AI', () => {
    const none = open(VIEW);
    none.http.expectNone(r => r.url.endsWith('/review/link'));
    const { http, shown } = open({ ...VIEW, linkOpen: true });
    http.expectOne(r => r.url.endsWith('/review/link')).flush({ ...VIEW, link: { code: 'missed_weekday', note: 'Works late on Fridays' } });
    expect(shown()).toContain('"Works late on Fridays"');
    expect(shown()).toContain(EN['ai.tag']);
  });

  it('says what a locked cause is instead of the cause', () => {
    const { shown } = open({ ...VIEW, review: { ...VIEW.review!, cause: 'locked' } });
    expect(shown()).toContain(EN['pro.learn']);
    expect(shown()).not.toContain('ate more than planned');
  });

  it('has words in both languages for everything the engine can say', () => {
    const kinds = ['sessions', 'protein', 'eat_enough', 'on_target', 'weekend', 'log_food', 'weigh', 'waist'];
    const keys = [
      ...['early', 'unsure', 'working', 'recomp', 'fast', 'stalled', 'away', 'steady', 'drifting'].map(v => 'rv.verdict.' + v),
      ...['early', 'unsure', 'working', 'recomp', 'steady'].map(v => 'rv.why.' + v),
      ...['ate_over', 'ate_under', 'plan_off', 'unlogged'].map(c => 'rv.cause.' + c),
      ...['all_sessions', 'lifts_up', 'lifts_hold', 'waist_down', 'protein_ok', 'ate_little', 'lifts_down', 'missed_weekday', 'weekend_over', 'weekend_under', 'protein_low'].map(f => 'rv.find.' + f),
      ...kinds.map(k => 'rv.focus.' + k), ...kinds.map(k => `rv.focus.${k}.one`), ...kinds.map(k => 'rv.focusHow.' + k),
    ];
    for (const dict of [EN, ZH] as Record<string, string>[]) {
      expect(keys.filter(k => !dict[k])).toEqual([]);
    }
  });

  it('gives the waist in the user\'s unit', () => {
    const text = TestBed.inject(ReviewText);
    const f = { code: 'waist_down', good: true, params: { cm: 2.5 } };
    expect(text.finding(f, 'kg')).toContain('2.5 cm');
    expect(text.finding(f, 'lb')).toContain('1.0 in');
  });
});
