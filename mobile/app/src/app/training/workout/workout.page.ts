import { Component, OnDestroy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { Router } from '@angular/router';
import { AlertController, IonContent, IonIcon, IonSpinner } from '@ionic/angular/standalone';
import { addIcons } from 'ionicons';
import { add, checkmark, chevronBack, chevronForward, close, informationCircleOutline, remove, swapHorizontal, trophyOutline, trendingUp } from 'ionicons/icons';
import { I18n, TPipe } from '../../i18n/i18n.service';
import { Alternative, TrainingDay, TrainingExercise, TrainingService, TrainingSummary, displayLoad, toKg } from '../../services/training.service';
import { localDateString } from '../../services/progress.service';
import { TrainingText } from '../training-text';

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
  imports: [CommonModule, IonContent, IonIcon, IonSpinner, TPipe],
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

  /** Rest between sets: when it ends, and what is left, in seconds. */
  restEndsAt = 0;
  restLeft = 0;
  private timer: ReturnType<typeof setInterval> | null = null;
  /** After the rest, move on to the next exercise. */
  private advanceAfterRest = false;

  alternatives: Alternative[] | null = null;
  swapping = false;
  finishing = false;
  summary: TrainingSummary | null = null;

  private readonly date = localDateString();

  constructor(
    private training: TrainingService,
    readonly text: TrainingText,
    private i18n: I18n,
    private router: Router,
    private alerts: AlertController
  ) {
    addIcons({ add, checkmark, chevronBack, chevronForward, close, informationCircleOutline, remove, swapHorizontal, trophyOutline, trendingUp });
  }

  ionViewWillEnter() {
    this.load(true);
  }

  ngOnDestroy() {
    this.stopTimer();
  }

  private load(firstTime: boolean) {
    this.training.day(this.date).subscribe({
      next: day => {
        this.day = day;
        this.loading = false;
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

  get unit(): 'kg' | 'lb' {
    return this.day?.unit ?? 'kg';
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
    const e = this.current;
    if (!e) return;
    const from = this.editing !== null ? e.done.find(s => s.setIndex === this.editing) : e.done[e.done.length - 1];
    const kg = from?.weightKg ?? e.weightKg;
    this.weight = kg != null ? Number(displayLoad(kg, this.unit)) : 0;
    this.reps = from?.reps ?? e.reps ?? e.low;
    this.seconds = from?.seconds ?? e.seconds ?? e.low;
    // after a set at the target, the next one aims for the target again, not what was just done
    if (this.editing === null && from && e.reps != null && (from.reps ?? 0) > e.reps) this.reps = e.reps;
  }

  go(i: number) {
    if (!this.day || i < 0 || i >= this.day.exercises.length) return;
    this.index = i;
    this.editing = null;
    this.showCues = false;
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

  logSet() {
    const e = this.current;
    if (!e || this.saving) return;
    const index = this.editing ?? e.done.length;
    const body =
      e.load === 'time'
        ? { seconds: this.seconds }
        : { reps: this.reps, weightKg: e.load === 'weight' ? toKg(this.weight, this.unit) : null };
    this.saving = true;
    this.training.logSet(e.id, index, body, this.date).subscribe({
      next: saved => {
        this.saving = false;
        const done = e.done.filter(s => s.setIndex !== saved.setIndex);
        done.push(saved);
        done.sort((a, b) => a.setIndex - b.setIndex);
        e.done = done;
        const corrected = this.editing !== null;
        this.editing = null;
        this.prefill();
        if (corrected) return;
        const lastOfExercise = e.done.length >= e.sets;
        const lastOfWorkout = lastOfExercise && !this.nextExercise;
        if (!lastOfWorkout) this.startRest(e.restSeconds, lastOfExercise);
      },
      error: () => {
        this.saving = false;
        this.notSaved();
      },
    });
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
    }
  }

  extendRest() {
    this.restEndsAt += 30_000;
    this.tick();
  }

  endRest() {
    this.stopTimer();
    this.restLeft = 0;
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

  openSwap() {
    const e = this.current;
    if (!e) return;
    this.alternatives = [];
    this.swapping = true;
    this.training.alternatives(e.id).subscribe({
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
    const e = this.current;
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
    const alert = await this.alerts.create({
      header: this.i18n.t('common.notSaved'),
      message: this.i18n.t('common.notSavedMessage'),
      buttons: [this.i18n.t('common.ok')],
    });
    await alert.present();
  }
}
