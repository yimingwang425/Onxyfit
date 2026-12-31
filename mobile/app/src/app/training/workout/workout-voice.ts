import { signal } from '@angular/core';
import { I18n } from '../../i18n/i18n.service';
import { CoachService } from '../../services/coach.service';
import { SetDone, TrainingExercise } from '../../services/training.service';
import { Heard, VoiceContext, understand } from '../../voice/understand';
import type { VoiceReply } from '../../voice/voice-card.component';
import type { WorkoutPage } from './workout.page';

/** Nobody does a set this soon after logging one, so another report is more likely a repeat or a correction. */
const TOO_SOON_MS = 20_000;
/** An answer that needs nothing back goes away by itself, after time to read it and to undo. */
const CLEAR_AFTER_MS = 7000;

type Values = { weight?: number; reps?: number; seconds?: number };

/** A question on the card, waiting for a yes, a no or a better answer. */
type Pending =
  | { kind: 'set'; values: Values; thenNext?: boolean }
  | { kind: 'fix'; values: Values }
  | { kind: 'undo' }
  | { kind: 'pain' };

/**
 * Talking to the workout: what was said (understand.ts) becomes the same steps the buttons take. A set
 * is logged at once only when there is no doubt, and is always read back with a way to undo it.
 * Questions go to the coach.
 */
export class WorkoutVoice {
  readonly open = signal(false);
  readonly reply = signal<VoiceReply | null>(null);
  private pending: Pending | null = null;
  private said = '';
  private clearing: ReturnType<typeof setTimeout> | null = null;
  /** What to put back for "undo", after a correction. */
  private before: SetDone | null = null;

  constructor(private page: WorkoutPage, private coach: CoachService, private i18n: I18n, private listenAgain: () => void) {}

  start() {
    this.page.pacer.hush();
    if (this.page.pacer.running) this.page.stopPace();
    this.keep();
    this.pending = null;
    this.reply.set(null);
    this.open.set(true);
  }

  /** The microphone is on: say nothing over it, and let the card stay. */
  listening() {
    this.page.pacer.hush();
    this.keep();
  }

  close() {
    this.keep();
    this.pending = null;
    this.open.set(false);
    this.reply.set(null);
  }

  destroy() {
    this.close();
    this.page.pacer.hush();
  }

  // ------------------------------------------------------------------ what was said

  hear(text: string) {
    this.said = text;
    const e = this.page.upcoming;
    if (!e) return this.close();
    const waiting = this.pending;
    this.pending = null;
    // "where does it hurt?" - "the knee"
    const heard = understand(waiting?.kind === 'pain' ? `${text} 疼` : text, this.context(e));

    if (waiting && waiting.kind !== 'pain') {
      if (heard.do === 'yes') return this.settle(waiting);
      if (heard.do === 'no') return this.refuse(waiting);
      // "no, 7": the rest of what was asked still stands
      if ((heard.do === 'set' || heard.do === 'fix') && waiting.kind === 'set' && hasNumbers(heard)) {
        const values = { ...waiting.values, ...numbersOf(heard) };
        return heard.sure ? this.log(values, waiting.thenNext) : this.askSet(values, waiting.thenNext);
      }
      if ((heard.do === 'set' || heard.do === 'fix') && waiting.kind === 'fix' && hasNumbers(heard)) {
        return heard.sure ? this.correct(numbersOf(heard)) : this.askFix(numbersOf(heard));
      }
    }
    this.act(heard, e);
  }

  private act(h: Heard, e: TrainingExercise) {
    const page = this.page;
    switch (h.do) {
      case 'set':
        return this.report(h);
      case 'weight':
        page.moveOn();
        page.setValues(numbersOf(h));
        return this.answer(this.i18n.t('v.nextIs', { set: this.setText(this.screen(), page.current as TrainingExercise) }));
      case 'lighter':
      case 'heavier':
        page.moveOn();
        page.step('weight', h.do === 'lighter' ? -1 : 1);
        return this.answer(this.i18n.t('v.nextIs', { set: this.setText(this.screen(), page.current as TrainingExercise) }));
      case 'fix':
        if (!page.lastSet) return hasNumbers(h) ? this.askSet(numbersOf(h)) : this.answer(this.i18n.t('v.nothingLogged'));
        if (!hasNumbers(h)) {
          this.pending = { kind: 'fix', values: {} };
          return this.ask(this.i18n.t('v.fixTo', { n: page.lastSet.set.setIndex + 1 }), []);
        }
        return h.sure ? this.correct(numbersOf(h)) : this.askFix(numbersOf(h));
      case 'undo':
        if (!page.lastSet) return this.answer(this.i18n.t('v.nothingLogged'));
        if (page.lastSet.at) return this.undo();
        this.pending = { kind: 'undo' };
        return this.ask(this.i18n.t('v.undoWhich', { n: page.lastSet.set.setIndex + 1, set: this.doneText(page.lastSet.set, page.lastSet.exercise) }));
      case 'pain':
        if (!h.place) {
          this.pending = { kind: 'pain' };
          return this.ask(this.i18n.t('v.painWhere'), []);
        }
        this.close();
        page.hurts(h.place);
        return this.say(this.i18n.t('v.pain', { place: this.i18n.t('pain.' + h.place) }));
      case 'stop':
        page.pacer.stop();
        return this.show({ text: this.i18n.t('v.stopNow'), tone: 'warn' }, true);
      case 'rest':
        page.rest(h.seconds ?? 30);
        return this.answer(this.i18n.t('v.rest', { n: h.seconds ?? 30 }));
      case 'skip':
        page.startNext();
        if (h.weight !== undefined) page.setValues({ weight: h.weight });
        return this.answer(page.plan());
      case 'again':
        page.moveOn(true);
        page.addSet();
        return this.answer(this.i18n.t('v.again', { n: e.sets }));
      case 'next':
        // "60 for 8, next exercise": the set comes first, if it is not in yet
        if (hasNumbers(h) && !page.exerciseDone && !page.resting) {
          this.pending = { kind: 'set', values: numbersOf(h), thenNext: true };
          return this.ask(this.i18n.t('v.logThenNext', { set: this.setText(this.fill(numbersOf(h)), page.current as TrainingExercise) }));
        }
        return this.next();
      case 'swap':
        this.close();
        page.moveOn();
        page.openSwap();
        return this.say(this.i18n.t('v.swap'));
      case 'finish':
        this.close();
        page.finish();
        return;
      case 'plan':
        return this.answer(page.plan());
      case 'left':
        return this.answer(this.i18n.t('v.left', { n: Math.max(0, e.sets - e.done.length), name: page.text.name(e.name) }));
      case 'later':
        return this.answer(this.i18n.t('v.later'));
      case 'ask':
        return this.askCoach();
      default:
        return this.show({ text: this.i18n.t('v.notSure'), actions: [{ id: 'coach', label: this.i18n.t('v.askCoach') }] }, true);
    }
  }

  tap(id: string) {
    const waiting = this.pending;
    if (id === 'yes' && waiting) {
      this.pending = null;
      this.settle(waiting);
    } else if (id === 'no' && waiting) {
      this.pending = null;
      this.refuse(waiting);
    } else if (id === 'undo') {
      if (this.before) this.restore();
      else this.undo();
    } else if (id === 'coach') {
      this.askCoach();
    } else if (id === 'open') {
      this.close();
      this.page.openCoach();
    }
  }

  private settle(p: Pending) {
    if (p.kind === 'set') this.log(p.values, p.thenNext);
    else if (p.kind === 'fix') this.correct(p.values);
    else if (p.kind === 'undo') this.undo();
  }

  private refuse(p: Pending) {
    if (p.kind === 'set' && p.thenNext) return this.next();
    this.answer(this.i18n.t('v.notLogged'));
  }

  // ------------------------------------------------------------------ sets

  private report(h: Heard) {
    const last = this.page.lastSet;
    const values = numbersOf(h);
    if (last?.at && Date.now() - last.at < TOO_SOON_MS) {
      this.pending = { kind: 'set', values };
      return this.ask(this.i18n.t('v.tooSoon', { n: last.set.setIndex + 1, set: this.setText(this.fill(values), this.page.upcoming as TrainingExercise) }));
    }
    if (!h.sure || this.page.allSetsDone) return this.askSet(values);
    this.log(values);
  }

  private askSet(values: Values, thenNext?: boolean) {
    this.pending = { kind: 'set', values, thenNext };
    this.ask(this.i18n.t('v.confirmSet', { set: this.setText(this.fill(values), this.page.upcoming as TrainingExercise) }));
  }

  private log(values: Values, thenNext = false) {
    this.page.startNext(true);
    this.page.setValues(values);
    const e = this.page.current as TrainingExercise;
    this.wait();
    this.page.logSet(saved => {
      this.before = null;
      const set = this.doneText(saved, e);
      if (thenNext) {
        if (this.page.resting) this.page.endRest();
        if (this.page.current === e) this.page.go(this.page.index + 1);
      }
      const then = thenNext ? this.page.plan() : this.page.resting ? this.i18n.t('v.restFor', { n: e.restSeconds }) : '';
      this.answer(`${this.i18n.t('v.logged', { n: saved.setIndex + 1, set })}${this.i18n.lang() === 'zh' ? '' : ' '}${then}`.trim(), 'good', true);
    });
  }

  private askFix(values: Values) {
    const last = this.page.lastSet;
    if (!last) return;
    this.pending = { kind: 'fix', values };
    this.ask(this.i18n.t('v.confirmFix', { n: last.set.setIndex + 1, set: this.setText({ ...this.valuesOf(last.set), ...values }, last.exercise) }));
  }

  private correct(values: Values) {
    const last = this.page.lastSet;
    if (!last) return;
    const before = { ...last.set };
    this.wait();
    this.page.changeSet(last.exercise, last.set, values, saved => {
      this.before = before;
      this.answer(this.i18n.t('v.fixed', { n: saved.setIndex + 1, set: this.doneText(saved, last.exercise) }), 'good', true);
    });
  }

  /** Undo a correction. */
  private restore() {
    const last = this.page.lastSet;
    const before = this.before;
    this.before = null;
    if (!last || !before) return;
    this.wait();
    this.page.changeSet(last.exercise, last.set, this.valuesOf(before), saved =>
      this.answer(this.i18n.t('v.fixed', { n: saved.setIndex + 1, set: this.doneText(saved, last.exercise) }))
    );
  }

  private undo() {
    const last = this.page.lastSet;
    if (!last) return;
    this.before = null;
    this.wait();
    this.page.removeSet(last.exercise, last.set, () => this.answer(this.i18n.t('v.undone', { n: last.set.setIndex + 1 })));
  }

  private next() {
    if (!this.page.nextExercise) return this.answer(this.i18n.t('v.lastExercise'));
    const from = this.page.current;
    if (this.page.resting) this.page.endRest();
    if (this.page.current === from) this.page.go(this.page.index + 1);
    this.answer(this.page.plan());
  }

  // ------------------------------------------------------------------ the coach

  private askCoach() {
    const e = this.page.upcoming;
    if (!e) return;
    const said = this.said;
    this.show({ text: '', busy: true }, true);
    const where = this.i18n.t('v.where', { name: this.page.text.name(e.name), n: Math.min(e.done.length + 1, e.sets), total: e.sets });
    this.coach.send(where + said).subscribe({
      next: m => {
        // the card may have been closed, or something else said, while waiting
        if (!this.open() || this.said !== said) return;
        const changes = (m.actions ?? []).length > 0;
        this.show({ text: m.text, ai: true, actions: changes ? [{ id: 'open', label: this.i18n.t('v.seeCoach'), primary: true }] : [] }, true);
        this.say(m.text);
      },
      error: () => {
        if (this.open() && this.said === said) this.show({ text: this.i18n.t('coach.sendFailed') }, true);
      },
    });
  }

  // ------------------------------------------------------------------ the card

  /** Ask, out loud too, then listen for the answer. */
  private async ask(text: string, actions?: VoiceReply['actions']) {
    this.show(
      {
        text,
        actions: actions ?? [
          { id: 'yes', label: this.i18n.t('v.yes'), primary: true },
          { id: 'no', label: this.i18n.t('v.no') },
        ],
      },
      true
    );
    const asked = this.pending;
    await this.page.pacer.speak(text, this.i18n.lang());
    if (this.open() && asked && this.pending === asked) this.listenAgain();
  }

  private answer(text: string, tone?: 'good', undo = false) {
    this.show({ text, tone, actions: undo ? [{ id: 'undo', label: this.i18n.t('v.undo') }] : [] }, false);
    this.say(text);
  }

  private show(reply: VoiceReply, stay: boolean) {
    this.keep();
    this.reply.set({ heard: this.said, ...reply });
    if (!stay) this.clearing = setTimeout(() => this.close(), CLEAR_AFTER_MS);
  }

  private wait() {
    this.show({ text: '', busy: true }, true);
  }

  private keep() {
    if (this.clearing) clearTimeout(this.clearing);
    this.clearing = null;
  }

  private say(text: string) {
    this.page.pacer.speak(text, this.i18n.lang());
  }

  // ------------------------------------------------------------------ words

  private context(e: TrainingExercise): VoiceContext {
    const v = this.fill({});
    return { load: e.load, unit: this.page.unit, weight: v.weight, reps: v.reps, perHand: e.perHand, names: [e.name.en, e.name.zh] };
  }

  /** What was said, with the rest as it is on the screen. */
  private fill(values: Values): Values {
    const e = this.page.upcoming;
    return { ...(e && e !== this.page.current ? this.page.valuesFor(e) : this.screen()), ...values };
  }

  private screen(): Values {
    return { weight: this.page.weight, reps: this.page.reps, seconds: this.page.seconds };
  }

  private valuesOf(s: SetDone): Values {
    return { weight: s.weightKg != null ? Number(this.page.load2(s.weightKg)) : undefined, reps: s.reps ?? undefined, seconds: s.seconds ?? undefined };
  }

  private doneText(s: SetDone, e: TrainingExercise): string {
    return this.setText(this.valuesOf(s), e);
  }

  setText(v: Values, e: TrainingExercise): string {
    if (e.load === 'time') return this.i18n.t('v.setTime', { n: v.seconds ?? 0 });
    if (e.load === 'weight') return this.i18n.t('v.setWeight', { w: v.weight ?? 0, unit: this.i18n.t('v.' + this.page.unit), n: v.reps ?? 0 });
    return this.i18n.t('v.setReps', { n: v.reps ?? 0 });
  }
}

function numbersOf(h: Heard): Values {
  const out: Values = {};
  if (h.weight !== undefined) out.weight = h.weight;
  if (h.reps !== undefined) out.reps = h.reps;
  if (h.seconds !== undefined) out.seconds = h.seconds;
  return out;
}

function hasNumbers(h: Heard): boolean {
  return h.weight !== undefined || h.reps !== undefined || h.seconds !== undefined;
}
