import { Injectable, Pipe, PipeTransform, inject, signal } from '@angular/core';
import { EN, Messages } from './en';
import { ZH } from './zh';

export type Lang = 'en' | 'zh';
/** What the user chose in Settings; 'system' follows the phone's language. */
export type LangSetting = Lang | 'system';

const STORAGE_KEY = 'lang';
const DICTS: Record<Lang, Partial<Messages>> = { en: EN, zh: ZH };

/**
 * The app's language for the phone's preferred languages, most preferred first: the first of them
 * that is Chinese (any region or script) or English decides; anything else gets English.
 */
export function langFor(preferred: readonly string[]): Lang {
  const known = preferred.find(l => /^(zh|en)\b/i.test(l));
  return known && /^zh/i.test(known) ? 'zh' : 'en';
}

/**
 * The app's two languages. Text is looked up by key, with {name} placeholders filled from params;
 * a key missing in Chinese falls back to English, so a new string never shows up blank.
 */
@Injectable({ providedIn: 'root' })
export class I18n {
  readonly lang = signal<Lang>('en');

  constructor() {
    this.apply(this.setting());
  }

  setting(): LangSetting {
    const saved = localStorage.getItem(STORAGE_KEY);
    return saved === 'en' || saved === 'zh' ? saved : 'system';
  }

  set(setting: LangSetting) {
    if (setting === 'system') localStorage.removeItem(STORAGE_KEY);
    else localStorage.setItem(STORAGE_KEY, setting);
    this.apply(setting);
  }

  t(key: keyof Messages | string, params?: Record<string, string | number>): string {
    return this.in(this.lang(), key, params);
  }

  /** In a given language, whatever the app runs in: for text written to someone else. */
  in(lang: Lang, key: keyof Messages | string, params?: Record<string, string | number>): string {
    const text = (DICTS[lang] as Record<string, string>)[key] ?? (EN as Record<string, string>)[key] ?? key;
    return params ? text.replace(/\{(\w+)\}/g, (m, name) => (name in params ? String(params[name]) : m)) : text;
  }

  /** A date in the app's language, e.g. "Tue, Dec 15" or "12月15日 周二". */
  date(d: Date, options: Intl.DateTimeFormatOptions = { weekday: 'short', month: 'short', day: 'numeric' }): string {
    return new Intl.DateTimeFormat(this.lang() === 'zh' ? 'zh-CN' : 'en-US', options).format(d);
  }

  private apply(setting: LangSetting) {
    const lang = setting === 'system' ? langFor(navigator.languages?.length ? navigator.languages : [navigator.language]) : setting;
    this.lang.set(lang);
    document.documentElement.lang = lang === 'zh' ? 'zh-CN' : 'en';
  }
}

/** `{{ 'home.today' | t }}` or `{{ 'home.kcal' | t: { n: 120 } }}`; follows a change of language. */
@Pipe({ name: 't', standalone: true, pure: false })
export class TPipe implements PipeTransform {
  private i18n = inject(I18n);
  transform(key: string, params?: Record<string, string | number>): string {
    return this.i18n.t(key, params);
  }
}
