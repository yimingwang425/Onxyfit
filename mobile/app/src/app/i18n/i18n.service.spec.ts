import { TestBed } from '@angular/core/testing';
import { I18n, langFor } from './i18n.service';

describe('I18n', () => {
  afterEach(() => localStorage.removeItem('lang'));

  it('follows the first of the phone languages that it has', () => {
    expect(langFor(['zh-CN', 'en-US'])).toBe('zh');
    expect(langFor(['zh-Hant-TW'])).toBe('zh');
    expect(langFor(['en-SG', 'zh-SG'])).toBe('en');
    expect(langFor(['ms-MY', 'zh-MY'])).toBe('zh');
    expect(langFor(['fr-FR'])).toBe('en');
    expect(langFor([])).toBe('en');
  });

  it('uses the language chosen in settings over the phone', () => {
    const i18n = TestBed.inject(I18n);
    i18n.set('zh');
    expect(i18n.t('tab.today')).toBe('今天');
    i18n.set('en');
    expect(i18n.t('tab.today')).toBe('Today');
    i18n.set('system');
    expect(localStorage.getItem('lang')).toBeNull();
  });

  it('fills placeholders and falls back to the key for unknown text', () => {
    const i18n = TestBed.inject(I18n);
    i18n.set('en');
    expect(i18n.t('home.sessionMeta', { n: 5, min: 45 })).toBe('5 exercises · about 45 min');
    expect(i18n.t('no.such.key')).toBe('no.such.key');
  });
});
