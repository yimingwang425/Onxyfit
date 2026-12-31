import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink } from '@angular/router';
import { IonBackButton, IonButtons, IonContent, IonHeader, IonIcon, IonSpinner, IonTitle, IonToolbar } from '@ionic/angular/standalone';
import { addIcons } from 'ionicons';
import { checkmarkCircle, ellipseOutline } from 'ionicons/icons';
import { of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import { I18n, TPipe } from '../i18n/i18n.service';
import { Finding, Focus, ReviewService, ReviewView, WeekNumbers } from '../services/review.service';
import { TrainingService } from '../services/training.service';
import { ReviewReminderService } from '../services/review-reminder.service';
import { ReviewReminderComponent } from './review-reminder.component';
import { ReviewText } from './review-text';

const KG_PER_LB = 0.45359237;

/**
 * The weekly review: whether it is working and why not, what the logs show, and the one thing the
 * user picks to work on this week. All of it comes from the server's engine; the model only says which
 * of the coach's notes explains a pattern, after the page is up.
 */
@Component({
  selector: 'app-review',
  standalone: true,
  templateUrl: './review.page.html',
  styleUrls: ['./review.page.scss'],
  imports: [CommonModule, RouterLink, TPipe, IonHeader, IonToolbar, IonTitle, IonButtons, IonBackButton, IonContent, IonIcon, IonSpinner, ReviewReminderComponent],
})
export class ReviewPage {
  view: ReviewView | null = null;
  loading = true;
  failed = false;
  saving = false;
  saveFailed = false;
  unit: 'kg' | 'lb' = 'kg';
  readonly marks = ['trained', 'food', 'weighed'] as const;

  constructor(
    private reviews: ReviewService,
    private training: TrainingService,
    private reminders: ReviewReminderService,
    readonly text: ReviewText,
    private i18n: I18n
  ) {
    addIcons({ checkmarkCircle, ellipseOutline });
  }

  ionViewWillEnter() {
    this.training
      .day()
      .pipe(catchError(() => of(null)))
      .subscribe(day => (this.unit = day?.unit ?? 'kg'));
    this.load();
  }

  load() {
    this.failed = false;
    this.reviews.get().subscribe({
      next: view => {
        this.view = view;
        this.loading = false;
        if (view.available) this.reminders.seen(view.weekStart);
        // the page stands without it, so a failure is not worth a word
        if (view.linkOpen) this.reviews.findLink().subscribe({ next: v => this.view && (this.view = { ...this.view, link: v.link }), error: () => undefined });
      },
      error: () => {
        this.loading = false;
        this.failed = !this.view;
      },
    });
  }

  /** "Dec 13 – Dec 19". */
  get range(): string {
    const r = this.view?.review;
    const day = (s: string) => this.i18n.date(new Date(s + 'T12:00'), { month: 'short', day: 'numeric' });
    return r ? `${day(r.from)} – ${day(r.to)}` : '';
  }

  /** The weight trend a week, only where the verdict stands behind it. */
  get change(): string {
    const r = this.view?.review;
    if (!r || r.weeklyChangeKg == null || r.verdict === 'early' || r.verdict === 'unsure') return '';
    const v = this.unit === 'lb' ? r.weeklyChangeKg / KG_PER_LB : r.weeklyChangeKg;
    const shown = Math.abs(v) < 0.05 ? '0' : `${v > 0 ? '+' : '−'}${Math.abs(v).toFixed(1)}`;
    return this.i18n.t('prog.perWeek', { delta: shown, unit: this.unit });
  }

  /** The sentence under the verdict: why, or what is missing to tell. */
  get why(): string {
    const r = this.view?.review;
    if (!r || r.cause === 'locked') return '';
    if (r.cause) return this.i18n.t('rv.cause.' + r.cause);
    if (r.verdict === 'early' && r.weighInsNeeded > 0) return this.i18n.t(r.weighInsNeeded === 1 ? 'rv.why.early.one' : 'rv.why.early.n', { n: r.weighInsNeeded });
    return this.i18n.t('rv.why.' + r.verdict);
  }

  findings(good: boolean): Finding[] {
    return (this.view?.review?.findings ?? []).filter(f => f.good === good);
  }

  dayLabel(date: string): string {
    return this.i18n.t('home.weekdays').split(',')[new Date(date + 'T12:00').getDay()];
  }

  /** The week's numbers, each against its target and the week before. */
  get rows(): { label: string; now: string; of: string; before: string }[] {
    const r = this.view?.review;
    if (!r) return [];
    const n = r.week;
    const old = (pick: (w: WeekNumbers) => number | null) => (r.before && pick(r.before) != null ? this.number(pick(r.before)) : '–');
    return [
      { label: 'rv.num.trained', now: this.number(n.trained), of: n.planned ? ` / ${n.planned}` : '', before: old(w => w.trained) },
      { label: 'rv.num.kcal', now: this.number(n.avgKcal), of: n.avgTargetKcal ? ` / ${this.number(n.avgTargetKcal)}` : '', before: old(w => w.avgKcal) },
      { label: 'rv.num.protein', now: this.number(n.avgProteinG), of: n.avgTargetProteinG ? ` / ${n.avgTargetProteinG}` : '', before: old(w => w.avgProteinG) },
      { label: 'rv.num.food', now: this.number(n.foodDays), of: '', before: old(w => w.foodDays) },
      { label: 'rv.num.weigh', now: this.number(n.weighIns), of: '', before: old(w => w.weighIns) },
    ];
  }

  get planChanged(): boolean {
    const p = this.view?.plan;
    return !!p && (p.kcalBefore !== p.kcalNow || p.sessionsBefore !== p.sessionsNow);
  }

  number(v: number | null): string {
    return v == null ? '–' : v.toLocaleString('en-US');
  }

  /** This week's options; what was already chosen stays in the list when the options have moved on. */
  get options(): Focus[] {
    const options = this.view?.review?.options ?? [];
    const f = this.view?.focus;
    return f && !options.some(o => o.kind === f.kind) ? [f, ...options] : options;
  }

  chosen(o: Focus): boolean {
    return this.view?.focus?.kind === o.kind;
  }

  /** What the row says: the target agreed on, once it is chosen. */
  shown(o: Focus): Focus {
    return this.chosen(o) ? this.view!.focus! : o;
  }

  /** Tapping the chosen one lets it go. */
  choose(o: Focus) {
    if (this.saving) return;
    this.saving = true;
    this.saveFailed = false;
    this.reviews.choose(this.chosen(o) ? null : o.kind).subscribe({
      next: view => {
        this.view = view;
        this.saving = false;
      },
      error: () => {
        this.saving = false;
        this.saveFailed = true;
      },
    });
  }

  /** What to ask the coach about a weekday that keeps being missed. */
  moveIt(f: Finding): string {
    return this.i18n.t('rv.moveSay', { day: this.text.weekday(f.params['day']) });
  }
}
