import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';
import { Router, RouterLink } from '@angular/router';
import { IonContent, IonIcon, IonRefresher, IonRefresherContent, IonSpinner } from '@ionic/angular/standalone';
import { addIcons } from 'ionicons';
import { alertCircleOutline, barbellOutline, checkmarkCircle, chevronForward, moonOutline, optionsOutline, play, restaurantOutline, swapHorizontalOutline } from 'ionicons/icons';
import { forkJoin } from 'rxjs';
import { I18n, TPipe } from '../../i18n/i18n.service';
import { AdjustRequest, Bilingual, DayAdjust, TrainingDay, TrainingService, TrainingWeek, TrainingWeekDay } from '../../services/training.service';
import { TrainingText } from '../../training/training-text';
import { localDateString } from '../../services/progress.service';

/**
 * Train: this week at a glance, today's session with the load for every exercise and why, and the
 * way into the workout. Everything here comes from the training engine on the server.
 */
import { MeButtonComponent } from '../../components/me-button/me-button.component';
@Component({
  selector: 'app-tab3',
  templateUrl: 'tab3.page.html',
  styleUrls: ['tab3.page.scss'],
  standalone: true,
  imports: [CommonModule, RouterLink, IonContent, IonIcon, IonSpinner, IonRefresher, IonRefresherContent, TPipe, MeButtonComponent],
})
export class Tab3Page {
  loading = true;
  error = false;
  noPlan = false;
  week: TrainingWeek | null = null;
  today: TrainingDay | null = null;
  todayIndex = new Date().getDay();
  /** Sets logged today, to say Continue rather than Start. */
  loggedSets = 0;

  constructor(
    private training: TrainingService,
    readonly text: TrainingText,
    private i18n: I18n,
    private router: Router
  ) {
    addIcons({ alertCircleOutline, barbellOutline, checkmarkCircle, chevronForward, moonOutline, optionsOutline, play, restaurantOutline, swapHorizontalOutline });
  }

  ionViewWillEnter() {
    this.load();
  }

  load(done?: () => void) {
    this.error = false;
    const date = localDateString();
    forkJoin({ week: this.training.week(date), today: this.training.day(date) }).subscribe({
      next: ({ week, today }) => {
        this.week = week;
        this.today = today;
        this.todayIndex = today.day;
        this.noPlan = !week.days.some(d => d.training) && !today.training;
        this.loggedSets = today.exercises.reduce((n, e) => n + e.done.length, 0);
        this.loading = false;
        done?.();
      },
      error: () => {
        this.error = true;
        this.loading = false;
        done?.();
      },
    });
  }

  refresh(event: CustomEvent) {
    this.load(() => (event.target as HTMLIonRefresherElement).complete());
  }

  weekdayLetter(d: TrainingWeekDay): string {
    return this.i18n.t('home.weekdays').split(',')[d.day] ?? '';
  }

  /** The next training day after today this week, for a rest day. */
  get nextSession(): TrainingWeekDay | null {
    return this.week?.days.find(d => d.training && d.day > this.todayIndex && !d.completed) ?? null;
  }

  /** The other training days of the week, after today. */
  get laterDays(): TrainingWeekDay[] {
    return this.week?.days.filter(d => d.training && d.day > this.todayIndex) ?? [];
  }

  dayName(d: TrainingWeekDay): string {
    return this.i18n.date(new Date(d.date + 'T12:00:00'), { weekday: 'short' });
  }

  sessionName(session: string): string {
    return this.i18n.t('session.' + session);
  }

  start() {
    this.router.navigate(['/workout']);
  }

  skipping = false;

  /** Not training today (or training after all): today's food targets follow on the server. */
  skip(skipped: boolean) {
    this.skipping = true;
    this.training.skip(skipped).subscribe({
      next: day => {
        this.today = day;
        this.skipping = false;
      },
      error: () => (this.skipping = false),
    });
  }

  // ------------------------------------------------------------------ today as it actually is

  readonly joints = ['knee', 'lower_back', 'shoulder', 'wrist', 'elbow'];
  adjusting = false;
  applying = false;
  pick: { minutes?: number; avoid?: string; unavailable: Set<string> } = { unavailable: new Set() };

  /** Shorter times than today's session, the ones worth offering. */
  get minuteChoices(): number[] {
    const planned = this.today?.adjust?.plannedMinutes ?? this.today?.minutes ?? 60;
    return [20, 30, 45].filter(m => m < planned);
  }

  /** What the user has that could be taken, among what today's session uses. */
  get equipmentChoices(): string[] {
    const have = this.week?.setup.equipment ?? [];
    const taken = this.today?.adjust?.unavailable ?? [];
    return have.filter(e => e !== 'band' && !taken.includes(e));
  }

  get picked(): boolean {
    return this.pick.minutes != null || this.pick.avoid != null || this.pick.unavailable.size > 0;
  }

  toggleAdjust() {
    this.adjusting = !this.adjusting;
    this.pick = { unavailable: new Set() };
  }

  toggleTaken(e: string) {
    if (this.pick.unavailable.has(e)) this.pick.unavailable.delete(e);
    else this.pick.unavailable.add(e);
  }

  applyAdjust() {
    const request: AdjustRequest = {};
    if (this.pick.minutes != null) request.minutes = this.pick.minutes;
    if (this.pick.avoid) request.avoid = this.pick.avoid;
    if (this.pick.unavailable.size) request.unavailable = [...this.pick.unavailable];
    this.sendAdjust(request);
  }

  clearAdjust() {
    this.sendAdjust({ clear: true });
  }

  private sendAdjust(request: AdjustRequest) {
    this.applying = true;
    this.training.adjust(request).subscribe({
      next: day => {
        this.today = day;
        this.adjusting = false;
        this.applying = false;
      },
      error: () => (this.applying = false),
    });
  }

  /** "About 25 min (planned 48) · sparing knee · without rack" */
  adjustSummary(a: DayAdjust): string {
    const parts = [this.i18n.t('adjust.summaryTime', { n: this.today?.minutes ?? 0, planned: a.plannedMinutes })];
    if (a.avoid) parts.push(this.i18n.t('adjust.summaryAvoid', { joint: this.i18n.t('joint.' + a.avoid) }));
    if (a.unavailable.length) parts.push(this.i18n.t('adjust.summaryWithout', { list: a.unavailable.map(e => this.i18n.t('eq.' + e)).join(this.i18n.t('adjust.sep')) }));
    return parts.join(' · ');
  }

  names(list: Bilingual[]): string {
    return list.map(n => this.text.name(n)).join(this.i18n.t('adjust.sep'));
  }
}
