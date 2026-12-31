import { Injectable } from '@angular/core';
import { I18n } from '../i18n/i18n.service';
import { Finding, Focus } from '../services/review.service';

const CM_PER_IN = 2.54;

/** The weekly review's codes and numbers in words. */
@Injectable({ providedIn: 'root' })
export class ReviewText {
  constructor(private i18n: I18n) {}

  /** "Do 3 workouts", "Weigh in once". */
  focus(f: Focus): string {
    return this.i18n.t(`rv.focus.${f.kind}${f.target === 1 ? '.one' : ''}`, { n: f.target });
  }

  finding(f: Finding, unit: 'kg' | 'lb'): string {
    const p = f.params;
    switch (f.code) {
      case 'missed_weekday':
        return this.i18n.t('rv.find.missed_weekday', { ...p, day: this.weekday(p['day']) });
      case 'weekend_over':
      case 'weekend_under':
        return this.i18n.t('rv.find.' + f.code, { kcal: Math.abs(p['weekend']), weekday: this.gap(p['weekday']) });
      case 'waist_down':
        return this.i18n.t('rv.find.waist_down', { delta: unit === 'lb' ? `${(p['cm'] / CM_PER_IN).toFixed(1)} in` : `${p['cm'].toFixed(1)} cm` });
      default:
        return this.i18n.t('rv.find.' + f.code, p);
    }
  }

  /** What a pattern was read from, for the ones that look further back than the week. */
  basis(f: Finding): string {
    const p = f.params;
    if (f.code === 'missed_weekday') return this.i18n.t('rv.basis.missed_weekday', { done: p['otherDone'], planned: p['otherPlanned'] });
    if (f.code === 'weekend_over' || f.code === 'weekend_under') return this.i18n.t('rv.basis.weekend', { ends: p['weekendDays'], days: p['weekdays'] });
    return '';
  }

  /** 0 is Sunday. */
  weekday(day: number): string {
    return this.i18n.date(new Date(2023, 0, 1 + day), { weekday: 'long' });
  }

  private gap(kcal: number): string {
    return Math.abs(kcal) < 50 ? this.i18n.t('rv.gap.on') : this.i18n.t(kcal > 0 ? 'rv.gap.over' : 'rv.gap.under', { kcal: Math.abs(kcal) });
  }
}
