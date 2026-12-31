import { Component, OnDestroy, ViewChild, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { Router, RouterLink } from '@angular/router';
import { AlertController, IonContent, IonIcon, IonSpinner } from '@ionic/angular/standalone';
import { addIcons } from 'ionicons';
import {
  add,
  alertCircle,
  checkmark,
  chevronBack,
  chevronForward,
  close,
  ellipseOutline,
  informationCircleOutline,
  optionsOutline,
  pulseOutline,
  remove,
  swapHorizontal,
  trophyOutline,
  trendingUp,
  videocamOutline,
  volumeHighOutline,
  volumeMuteOutline,
} from 'ionicons/icons';
import { mic } from 'ionicons/icons';
import { I18n, TPipe } from '../../i18n/i18n.service';
import { TempoPacer } from '../tempo-pacer';
import {
  Alternative,
  ExerciseGuide,
  JOINTS,
  PAIN_PLACES,
  SetDone,
  TrainingDay,
  TrainingExercise,
  TrainingService,
  TrainingSummary,
  displayLoad,
  toKg,
} from '../../services/training.service';
import { localDateString } from '../../services/progress.service';
import { TrainingText } from '../training-text';
import { MoveDemoComponent } from '../demo/move-demo.component';
import { FormCheckComponent } from '../form-check/form-check.component';
import { SquadService } from '../../services/squad.service';
import { CoachService } from '../../services/coach.service';
import { KeepAwake } from '../../services/keep-awake';
import { Listener } from '../../voice/listener';
import { VoiceCardComponent, voiceAgreed } from '../../voice/voice-card.component';
import { WorkoutVoice } from './workout-voice';

/**
 * The workout, one set at a time: the load and reps to do, already filled in from the engine's
 * suggestion, so a set is logged with one tap; a rest timer between sets; a swap when the
 * equipment is taken; and a summary at the end with personal bests and next time's targets.
 */
@Component({
  selector: 'app-workout',
  templateUrl: 'workout.page.html',
  styleUrls: ['workout.page.scss'],
  standalone: true,
  imports: [CommonModule, IonContent, IonIcon, IonSpinner, TPipe, MoveDemoComponent, FormCheckComponent, VoiceCardComponent, RouterLink],
})
export class WorkoutPage implements OnDestroy {
  day: TrainingDay | null = null;
  loading = true;
  error = false;
  index = 0;

  /** The set being entered, in the user's unit. */
  weight = 0;
  reps = 0;
  seconds = 0;
  /** A logged set being corrected, or null for the next one. */
  editing: number | null = null;
  saving = false;
  showCues = false;
  private warm = new Set<string>();

  /** Rest between sets: when it ends, and what is left, in seconds. */
  restEndsAt = 0;
  restLeft = 0;
  private timer: ReturnType<typeof setInterval> | null = null;
  /** After the rest, move on to the next exercise. */
  private advanceAfterRest = false;

  alternatives: Alternative[] | null = null;
  /** The exercise the swap sheet is for: usually the current one, or one that just hurt. */
  private swapFrom: TrainingExercise | null = null;
  swapping = false;

  /** How to do each of today's exercises, by id. */
  guides: Record<string, ExerciseGuide> = {};
  showGuide = false;
  /** The camera form check is open over the workout. */
  formCheck = false;
  /** The setup being noted for the current exercise, or null. */
  settingsDraft: Record<string, string> | null = null;

  /**
   * Asking how the set just logged felt, while resting: 'ask', then 'elsewhere' (where?) or
   * 'pain' (where?), then the answer: a fix for a place, or what happens after pain.
   */
  feedback: 'ask' | 'elsewhere' | 'pain' | 'fixed' | 'hurt' | 'thanks' | null = null;
  feedbackFor: { exercise: TrainingExercise; setIndex: number; body: { weightKg?: number | null; reps?: number | null; seconds?: number | null } } | null = null;
  feedbackPlace: string | null = null;
  avoidedJoint = false;
  readonly painPlaces = PAIN_PLACES;
  finishing = false;
  summary: TrainingSummary | null = null;
  /** The squad has something to say about this session. */
  squadTalking = false;

  /** The last set logged on this visit, with when; for "undo" and "that was 7". */
  private lastLogged: { exercise: TrainingExercise; set: SetDone; at: number } | null = null;

  @ViewChild(VoiceCardComponent) private voiceCard?: VoiceCardComponent;
  readonly voice: WorkoutVoice;
  readonly canListen: boolean;
  private readonly awake = new KeepAwake();

  private readonly date = localDateString();

  private readonly squad = inject(SquadService);

  constructor(
    private training: TrainingService,
    readonly text: TrainingText,
    private i18n: I18n,
    private router: Router,
    private alerts: AlertController,
    readonly pacer: TempoPacer,
    coach: CoachService,
    listener: Listener
  ) {
    this.canListen = listener.supported;
    this.voice = new WorkoutVoice(this, coach, i18n, () => this.voiceCard?.listen(true));
    addIcons({ add, alertCircle, checkmark, chevronBack, chevronForward, close, ellipseOutline, informationCircleOutline, mic, optionsOutline, pulseOutline, remove, swapHorizontal, trophyOutline, trendingUp, videocamOutline, volumeHighOutline, volumeMuteOutline });
  }

  ionViewWillEnter() {
    this.awake.on();
    this.load(true);
  }

  ionViewWillLeave() {
    this.awake.off();
    this.voice.destroy();
  }

  ngOnDestroy() {
    this.awake.off();
    this.voice.destroy();
    this.pacer.stop();
    this.stopTimer();
  }

  private load(firstTime: boolean) {
    this.training.day(this.date).subscribe({
      next: day => {
        this.day = day;
        this.loading = false;
        this.loadGuides();
        if (firstTime) {
          const next = day.exercises.findIndex(e => e.done.length < e.sets);
          this.index = next >= 0 ? next : 0;
        }
        this.index = Math.min(this.index, Math.max(0, day.exercises.length - 1));
        this.prefill();
      },
      error: () => {
        this.loading = false;
        this.error = true;
      },
    });
  }

  private loadGuides() {
    if (!this.day) return;
    this.training.guides(this.day.exercises.map(e => e.id)).subscribe({
      next: g => (this.guides = { ...this.guides, ...g }),
      error: () => {},
    });
  }

  get guide(): ExerciseGuide | null {
    return this.current ? this.guides[this.current.id] ?? null : null;
  }

  /** One cue per set, in movement order, so each set has one thing to think about. */
  get setCue(): string {
    const steps = this.text.list(this.guide?.steps);
    return steps.length ? steps[(this.setNumber - 1) % steps.length] : '';
  }

  /** The saved setup as one line: "Seat 4 · Grip 81 cm". */
  get settingsLine(): string {
    const e = this.current;
    const g = this.guide;
    if (!e || !g) return '';
    return g.settings
      .filter(k => e.settings?.[k])
      .map(k => `${this.i18n.t('set.' + k)} ${e.settings[k]}`)
      .join(' · ');
  }

  /** Counts the set's reps to the exercise's tempo; stopping early keeps the reps done. */
  pace() {
    const tempo = this.guide?.tempo;
    if (!tempo) return;
    this.pacer.start(tempo, this.reps, this.i18n.lang(), n => (this.reps = n));
  }

  stopPace() {
    const n = this.pacer.rep();
    this.pacer.stop();
    if (n > 0) this.reps = n;
  }

  canCheckForm(e: TrainingExercise): boolean {
    return FormCheckComponent.supports(e.id) && !this.exerciseDone;
  }

  /** The form check closed; the reps it counted fill the set (still editable before saving). */
  formChecked(reps: number | null) {
    this.formCheck = false;
    if (reps != null && reps > 0) this.reps = reps;
  }

  tempoText(g: ExerciseGuide): string {
    if (!g.tempo) return '';
    const [down, pause, up] = g.tempo;
    return this.i18n.t('g.tempoText', { down, pause, up });
  }

  // ------------------------------------------------------------------ setup notes

  openSettings() {
    const e = this.current;
    const g = this.guide;
    if (!e || !g?.settings.length) return;
    const draft: Record<string, string> = {};
    g.settings.forEach(k => (draft[k] = e.settings?.[k] ?? ''));
    this.settingsDraft = draft;
  }

  saveSettings() {
    const e = this.current;
    if (!e || !this.settingsDraft) return;
    const values = this.settingsDraft;
    this.training.saveSettings(e.id, values).subscribe({
      next: kept => {
        e.settings = kept;
        this.settingsDraft = null;
      },
      error: () => this.notSaved(),
    });
  }

  settingKeys(): string[] {
    return this.settingsDraft ? Object.keys(this.settingsDraft) : [];
  }

  // ------------------------------------------------------------------ how the set felt

  guideOf(e: TrainingExercise | undefined | null): ExerciseGuide | null {
    return e ? this.guides[e.id] ?? null : null;
  }

  /** The usual cause and fix for feeling the exercise somewhere it shouldn't be. */
  get feltFix() {
    const g = this.guideOf(this.feedbackFor?.exercise);
    return g?.wrongFeel.find(w => w.where === this.feedbackPlace) ?? null;
  }

  get targetMuscles(): string {
    const g = this.guideOf(this.feedbackFor?.exercise);
    return (g?.target ?? []).map(m => this.i18n.t('m.' + m)).join(' · ');
  }

  get feltPlaces(): string[] {
    return (this.guideOf(this.feedbackFor?.exercise)?.wrongFeel ?? []).map(w => w.where);
  }

  /** Whether a joint that hurt can be spared from now on: one the setup knows. */
  get sparable(): boolean {
    return !!this.feedbackPlace && (JOINTS as readonly string[]).includes(this.feedbackPlace);
  }

  feel(answer: 'target' | 'elsewhere' | 'pain') {
    if (answer === 'target') {
      this.sendFeel('target');
      this.feedback = 'thanks';
      return;
    }
    this.feedback = answer;
  }

  feltAt(place: string) {
    this.feedbackPlace = place;
    if (this.feedback === 'pain') {
      this.sendFeel('pain:' + place);
      this.avoidedJoint = false;
      this.feedback = 'hurt';
    } else {
      this.sendFeel('elsewhere:' + place);
      this.feedback = 'fixed';
    }
  }

  private sendFeel(feel: string) {
    const f = this.feedbackFor;
    if (!f) return;
    this.training.logSet(f.exercise.id, f.setIndex, { ...f.body, feel }, this.date).subscribe({
      next: saved => {
        const set = f.exercise.done.find(s => s.setIndex === saved.setIndex);
        if (set) set.feel = saved.feel;
      },
      error: () => {},
    });
  }

  /** From now on the whole plan goes easy on this joint. */
  avoidAlways() {
    const joint = this.feedbackPlace;
    if (!joint) return;
    this.training.setup().subscribe({
      next: setup => {
        const injuries = Array.from(new Set([...(setup.injuries ?? []), joint]));
        this.training.saveSetup({ injuries }).subscribe({
          next: () => (this.avoidedJoint = true),
          error: () => this.notSaved(),
        });
      },
      error: () => this.notSaved(),
    });
  }

  swapSparing() {
    const f = this.feedbackFor;
    const joint = this.feedbackPlace;
    this.endRest();
    if (f) this.openSwap(f.exercise, joint && (JOINTS as readonly string[]).includes(joint) ? joint : undefined);
  }

  private resetFeedback() {
    this.feedback = null;
    this.feedbackFor = null;
    this.feedbackPlace = null;
  }

  get unit(): 'kg' | 'lb' {
    return this.day?.unit ?? 'kg';
  }

  warmedUp(e: TrainingExercise, i: number): boolean {
    return this.warm.has(e.id + ':' + i);
  }

  tickWarmup(e: TrainingExercise, i: number) {
    const key = e.id + ':' + i;
    if (this.warm.has(key)) this.warm.delete(key);
    else this.warm.add(key);
  }

  get current(): TrainingExercise | null {
    return this.day?.exercises[this.index] ?? null;
  }

  get totalSets(): number {
    return this.day?.exercises.reduce((n, e) => n + e.sets, 0) ?? 0;
  }

  get doneSets(): number {
    return this.day?.exercises.reduce((n, e) => n + Math.min(e.done.length, e.sets), 0) ?? 0;
  }

  /** Which set is being entered, counting from 1. */
  get setNumber(): number {
    const e = this.current;
    if (!e) return 0;
    return (this.editing ?? e.done.length) + 1;
  }

  get exerciseDone(): boolean {
    const e = this.current;
    return !!e && this.editing === null && e.done.length >= e.sets;
  }

  get nextExercise(): TrainingExercise | null {
    return this.day?.exercises[this.index + 1] ?? null;
  }

  /** Fill the inputs: the set being corrected, else the last set done today, else the suggestion. */
  private prefill() {
    if (this.current) Object.assign(this, this.valuesFor(this.current, this.editing));
  }

  valuesFor(e: TrainingExercise, editing: number | null = null): { weight: number; reps: number; seconds: number } {
    const from = editing !== null ? e.done.find(s => s.setIndex === editing) : e.done[e.done.length - 1];
    const kg = from?.weightKg ?? e.weightKg;
    let reps = from?.reps ?? e.reps ?? e.low;
    // after a set at the target, the next one aims for the target again, not what was just done
    if (editing === null && from && e.reps != null && (from.reps ?? 0) > e.reps) reps = e.reps;
    return { weight: kg != null ? Number(displayLoad(kg, this.unit)) : 0, reps, seconds: from?.seconds ?? e.seconds ?? e.low };
  }

  go(i: number) {
    if (!this.day || i < 0 || i >= this.day.exercises.length) return;
    this.pacer.stop();
    this.index = i;
    this.editing = null;
    this.showCues = false;
    this.showGuide = false;
    this.settingsDraft = null;
    this.alternatives = null;
    this.prefill();
  }

  step(field: 'weight' | 'reps' | 'seconds', direction: 1 | -1) {
    const e = this.current;
    if (!e) return;
    if (field === 'weight') this.weight = Math.max(0, Math.round((this.weight + direction * (e.step ?? 1)) * 100) / 100);
    if (field === 'reps') this.reps = Math.max(0, this.reps + direction);
    if (field === 'seconds') this.seconds = Math.max(5, this.seconds + direction * 5);
  }

  edit(setIndex: number) {
    this.editing = this.editing === setIndex ? null : setIndex;
    this.prefill();
  }

  logSet(then?: (saved: SetDone) => void) {
    const e = this.current;
    if (!e || this.saving) return;
    if (this.pacer.running) this.stopPace();
    const index = this.editing ?? e.done.length;
    const body =
      e.load === 'time'
        ? { seconds: this.seconds }
        : { reps: this.reps, weightKg: e.load === 'weight' ? toKg(this.weight, this.unit) : null };
    this.saving = true;
    this.training.logSet(e.id, index, body, this.date).subscribe({
      next: saved => {
        this.saving = false;
        this.keepSet(e, saved);
        const corrected = this.editing !== null;
        this.editing = null;
        this.prefill();
        if (corrected) return;
        this.resetFeedback();
        this.feedbackFor = { exercise: e, setIndex: saved.setIndex, body };
        this.feedback = 'ask';
        const lastOfExercise = e.done.length >= e.sets;
        const lastOfWorkout = lastOfExercise && !this.nextExercise;
        if (!lastOfWorkout) this.startRest(e.restSeconds, lastOfExercise);
        this.lastLogged = { exercise: e, set: saved, at: Date.now() };
        then?.(saved);
      },
      error: () => {
        this.saving = false;
        this.notSaved();
      },
    });
  }

  private keepSet(e: TrainingExercise, saved: SetDone) {
    e.done = [...e.done.filter(s => s.setIndex !== saved.setIndex), saved].sort((a, b) => a.setIndex - b.setIndex);
  }

  // ------------------------------------------------------------------ steps the voice takes (workout-voice.ts)

  get resting(): boolean {
    return this.restLeft > 0;
  }

  /** The exercise the next set belongs to: while resting after the last set of one, that is the next one. */
  get upcoming(): TrainingExercise | null {
    return (this.advanceAfterRest ? this.nextExercise : null) ?? this.current;
  }

  /** Nothing is left to log here, so another set would be an extra one. */
  get allSetsDone(): boolean {
    const e = this.upcoming;
    return !!e && e.done.length >= e.sets;
  }

  /** The set "undo" and "that was 7" are about; without `at` when it is from before this visit. */
  get lastSet(): { exercise: TrainingExercise; set: SetDone; at?: number } | null {
    const l = this.lastLogged;
    if (l) {
      const set = l.exercise.done.find(s => s.setIndex === l.set.setIndex);
      if (set) return { exercise: l.exercise, set, at: l.at };
    }
    const e = this.current;
    return e?.done.length ? { exercise: e, set: e.done[e.done.length - 1] } : null;
  }

  /** Show the next exercise already, while the rest goes on. @param stay stay on this one instead */
  moveOn(stay = false) {
    this.editing = null;
    if (this.advanceAfterRest) {
      this.advanceAfterRest = false;
      if (!stay) this.go(this.index + 1);
    }
  }

  /** End the rest, or with none, go on when this exercise is done. @param toLog a set is about to be logged */
  startNext(toLog = false) {
    this.editing = null;
    if (this.resting) this.endRest();
    else if (this.exerciseDone && !toLog && this.nextExercise) this.go(this.index + 1);
    if (toLog && this.exerciseDone) this.addSet();
  }

  setValues(v: { weight?: number; reps?: number; seconds?: number }) {
    if (v.weight !== undefined) this.weight = v.weight;
    if (v.reps !== undefined) this.reps = v.reps;
    if (v.seconds !== undefined) this.seconds = v.seconds;
  }

  changeSet(e: TrainingExercise, set: SetDone, v: { weight?: number; reps?: number; seconds?: number }, then: (saved: SetDone) => void) {
    const body = {
      weightKg: v.weight !== undefined && e.load === 'weight' ? toKg(v.weight, this.unit) : set.weightKg,
      reps: v.reps ?? set.reps,
      seconds: v.seconds ?? set.seconds,
      ...(set.feel ? { feel: set.feel } : {}),
    };
    this.training.logSet(e.id, set.setIndex, body, this.date).subscribe({
      next: saved => {
        this.keepSet(e, saved);
        if (this.feedbackFor?.exercise === e && this.feedbackFor.setIndex === saved.setIndex) this.feedbackFor.body = body;
        if (this.current === e) this.prefill();
        then(saved);
      },
      error: () => this.notSaved(),
    });
  }

  removeSet(e: TrainingExercise, set: SetDone, then: () => void) {
    this.training.deleteSet(e.id, set.setIndex, this.date).subscribe({
      next: () => {
        e.done = e.done.filter(s => s.setIndex !== set.setIndex);
        this.lastLogged = null;
        this.stopTimer();
        this.restLeft = 0;
        this.advanceAfterRest = false;
        this.resetFeedback();
        this.go(this.day?.exercises.indexOf(e) ?? this.index);
        then();
      },
      error: () => this.notSaved(),
    });
  }

  rest(seconds: number) {
    if (this.resting) {
      this.restEndsAt += seconds * 1000;
      this.tick();
    } else {
      this.startRest(seconds, false);
    }
  }

  /** A joint hurts: kept with the last set, then the same choices as the buttons give. */
  hurts(place: string) {
    const last = this.lastSet;
    if (this.resting && this.feedbackFor) {
      this.feedback = 'pain';
      this.feltAt(place);
      return;
    }
    if (last) {
      this.feedbackFor = { exercise: last.exercise, setIndex: last.set.setIndex, body: { weightKg: last.set.weightKg, reps: last.set.reps, seconds: last.set.seconds } };
      this.sendFeel('pain:' + place);
      this.resetFeedback();
    }
    this.openSwap(undefined, (JOINTS as readonly string[]).includes(place) ? place : undefined);
  }

  /** The next set in a sentence. */
  plan(): string {
    const e = this.current;
    if (!e) return '';
    if (this.exerciseDone) return this.i18n.t('wo.allDone');
    return this.i18n.t('v.plan', { name: this.text.name(e.name), n: this.setNumber, total: e.sets, set: this.voice.setText({ weight: this.weight, reps: this.reps, seconds: this.seconds }, e) });
  }

  openCoach() {
    this.router.navigate(['/coach']);
  }

  addSet() {
    const e = this.current;
    if (e) {
      e.sets += 1;
      this.prefill();
    }
  }

  // ------------------------------------------------------------------ rest timer

  private startRest(seconds: number, advance: boolean) {
    this.advanceAfterRest = advance;
    this.restEndsAt = Date.now() + seconds * 1000;
    this.tick();
    this.stopTimer();
    this.timer = setInterval(() => this.tick(), 250);
  }

  private tick() {
    this.restLeft = Math.max(0, Math.ceil((this.restEndsAt - Date.now()) / 1000));
    if (this.restLeft === 0 && this.timer) {
      navigator.vibrate?.([200, 100, 200]);
      this.endRest();
      // for those who talk to it, it says what comes next, so the phone can stay where it is
      if (this.canListen && voiceAgreed() && !this.voice.open()) this.pacer.speak(this.plan(), this.i18n.lang());
    }
  }

  extendRest() {
    this.restEndsAt += 30_000;
    this.tick();
  }

  endRest() {
    this.stopTimer();
    this.restLeft = 0;
    this.resetFeedback();
    if (this.advanceAfterRest) {
      this.advanceAfterRest = false;
      this.go(this.index + 1);
    }
  }

  private stopTimer() {
    if (this.timer) clearInterval(this.timer);
    this.timer = null;
  }

  get restLabel(): string {
    const m = Math.floor(this.restLeft / 60);
    const s = this.restLeft % 60;
    return `${m}:${String(s).padStart(2, '0')}`;
  }

  // ------------------------------------------------------------------ swap

  openSwap(from?: TrainingExercise, avoid?: string) {
    const e = from ?? this.current;
    if (!e) return;
    this.swapFrom = e;
    this.alternatives = [];
    this.swapping = true;
    this.training.alternatives(e.id, avoid).subscribe({
      next: list => {
        this.alternatives = list;
        this.swapping = false;
      },
      error: () => {
        this.alternatives = null;
        this.swapping = false;
        this.notSaved();
      },
    });
  }

  swapTo(alt: Alternative) {
    const e = this.swapFrom ?? this.current;
    if (!e) return;
    this.swapping = true;
    this.training.swap(e.id, alt.id, this.date).subscribe({
      next: day => {
        this.swapping = false;
        this.alternatives = null;
        this.day = day;
        const i = day.exercises.findIndex(x => x.id === alt.id);
        this.go(i >= 0 ? i : this.index);
      },
      error: () => {
        this.swapping = false;
        this.notSaved();
      },
    });
  }

  // ------------------------------------------------------------------ leaving and finishing

  async close() {
    if (!this.doneSets || this.summary) {
      this.router.navigate(['/tabs/tab3']);
      return;
    }
    const alert = await this.alerts.create({
      message: this.i18n.t('wo.leaveNote'),
      buttons: [
        { text: this.i18n.t('common.cancel'), role: 'cancel' },
        { text: this.i18n.t('wo.leave'), handler: () => this.router.navigate(['/tabs/tab3']) },
      ],
    });
    await alert.present();
  }

  async finish() {
    if (this.doneSets < this.totalSets) {
      const alert = await this.alerts.create({
        message: this.i18n.t('wo.finishEarly'),
        buttons: [
          { text: this.i18n.t('common.cancel'), role: 'cancel' },
          { text: this.i18n.t('wo.finish'), handler: () => this.doFinish() },
        ],
      });
      await alert.present();
      return;
    }
    this.doFinish();
  }

  private doFinish() {
    this.finishing = true;
    this.stopTimer();
    this.restLeft = 0;
    this.training.finish(this.date).subscribe({
      next: s => {
        this.finishing = false;
        this.summary = s;
        // the squad talks it over in its own time; nothing on this page waits for it
        this.squad.after().subscribe({ next: talking => (this.squadTalking = talking), error: () => undefined });
      },
      error: () => {
        this.finishing = false;
        this.notSaved();
      },
    });
  }

  load2(kg: number | null): string {
    return displayLoad(kg, this.unit);
  }

  get volume(): string {
    const v = this.summary?.volumeKg ?? 0;
    return String(Math.round(this.unit === 'lb' ? v / 0.45359237 : v));
  }

  nextTarget(n: TrainingSummary['nextTime'][number]): string {
    if (n.seconds != null) return this.i18n.t('train.sec', { n: n.seconds });
    if (n.weightKg != null) return `${displayLoad(n.weightKg, this.unit)} ${this.unit} × ${n.reps}`;
    return n.reps != null ? `× ${n.reps}` : '';
  }

  done() {
    this.router.navigate(['/tabs/tab3']);
  }

  private async notSaved() {
    this.voice.close();
    const alert = await this.alerts.create({
      header: this.i18n.t('common.notSaved'),
      message: this.i18n.t('common.notSavedMessage'),
      buttons: [this.i18n.t('common.ok')],
    });
    await alert.present();
  }
}
