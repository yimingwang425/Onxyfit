import { Injectable } from '@angular/core';
import { I18n } from '../i18n/i18n.service';
import { Bilingual, TrainingExercise, displayLoad } from '../services/training.service';

/**
 * How training reads in the app's language: exercise names, targets and the reason behind each
 * suggestion. The server sends numbers and reason codes only, so both languages always agree.
 */
@Injectable({ providedIn: 'root' })
export class TrainingText {
  constructor(private i18n: I18n) {}

  name(text: Bilingual | null | undefined): string {
    if (!text) return '';
    return (this.i18n.lang() === 'zh' ? text.zh : text.en) || text.en;
  }

  /** A list in the app's language. */
  list(text: { en: string[]; zh: string[] } | null | undefined): string[] {
    if (!text) return [];
    return (this.i18n.lang() === 'zh' ? text.zh : text.en) || text.en || [];
  }

  unit(unit: 'kg' | 'lb'): string {
    return unit;
  }

  /** The plan for an exercise in a few words: "3 × 8–12 · 40 kg" or "2 × 20–60 s". */
  plan(e: TrainingExercise, unit: 'kg' | 'lb'): string {
    const range = e.load === 'time' ? this.i18n.t('train.secs', { low: e.low, high: e.high }) : this.i18n.t('train.reps', { low: e.low, high: e.high });
    const parts = [`${e.sets} × ${range}`];
    if (e.load === 'weight' && e.weightKg != null) {
      parts.push(`${displayLoad(e.weightKg, unit)} ${unit}${e.perHand ? ' ' + this.i18n.t('train.perHand') : ''}`);
    } else if (e.load === 'reps') {
      parts.push(this.i18n.t('train.bodyweight'));
    }
    if (e.perSide) parts.push(this.i18n.t('train.perSide'));
    return parts.join(' · ');
  }

  /** Today's target for one set: "40 kg × 9", "× 12" or "30 s". */
  target(e: TrainingExercise, unit: 'kg' | 'lb'): string {
    if (e.load === 'time') return this.i18n.t('train.sec', { n: e.seconds ?? e.low });
    const reps = e.reps ?? e.low;
    if (e.load === 'weight' && e.weightKg != null) return `${displayLoad(e.weightKg, unit)} ${unit} × ${reps}`;
    return `× ${reps}`;
  }

  /** Why the target is what it is, in a sentence; empty when there is nothing to say. */
  reason(e: TrainingExercise, unit: 'kg' | 'lb'): string {
    if (!e.reason) return '';
    if (e.reason === 'add_reps' && e.params?.['next'] != null) {
      return this.i18n.t('r.add_reps_next', { next: displayLoad(e.params['next'], unit), unit });
    }
    return this.i18n.t('r.' + e.reason, { low: e.low, high: e.high });
  }

  /** What was done last time, from the suggestion's params: "40 kg × 10, 10, 9". */
  last(e: TrainingExercise, unit: 'kg' | 'lb'): string {
    const p = e.params || {};
    if (Array.isArray(p['seconds'])) return this.i18n.t('train.sec', { n: p['seconds'].join(', ') });
    if (!Array.isArray(p['reps']) || !p['reps'].length) return '';
    const reps = p['reps'].join(', ');
    return p['weightKg'] != null ? `${displayLoad(p['weightKg'], unit)} ${unit} × ${reps}` : `× ${reps}`;
  }
}
