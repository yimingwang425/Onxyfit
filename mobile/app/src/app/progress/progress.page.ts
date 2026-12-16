import { Component, ElementRef, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { IonContent, IonIcon, IonRefresher, IonRefresherContent, IonSpinner } from '@ionic/angular/standalone';
import { addIcons } from 'ionicons';
import { checkmarkCircle } from 'ionicons/icons';
import { Chart } from 'chart.js/auto';
import { forkJoin, of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import { CheckIn, ProgressService, localDateString } from '../services/progress.service';
import { PlanService } from '../services/plan.service';
import { LiftTrend, StrengthProgress, TrainingService, displayLoad } from '../services/training.service';
import { I18n, TPipe } from '../i18n/i18n.service';
import { TrainingText } from '../training/training-text';

interface WeekRow {
  label: string;
  /** Sunday to Saturday; null for days still to come */
  days: (boolean | null)[];
  completed: number;
}

const HISTORY_DAYS = 90;
const WEEKS_SHOWN = 4;
const STRENGTH_DAYS = 84;

/**
 * Is it working: weight over time, strength lift by lift from the logged sets, and workouts
 * week by week.
 */
@Component({
  selector: 'app-progress',
  templateUrl: './progress.page.html',
  styleUrls: ['./progress.page.scss'],
  standalone: true,
  imports: [CommonModule, IonContent, IonSpinner, IonIcon, IonRefresher, IonRefresherContent, TPipe],
})
export class ProgressPage {
  @ViewChild('weightCanvas') private weightCanvas?: ElementRef<HTMLCanvasElement>;
  private chart?: Chart;

  loading = true;
  loadError = false;

  weights: { date: string; weight: number }[] = [];
  latestWeight: number | null = null;
  /** Change from the first to the latest weigh-in shown, in kg. */
  weightChange: number | null = null;

  strength: StrengthProgress | null = null;

  weeks: WeekRow[] = [];
  sessionsPerWeek = 0;
  dayLabels: string[] = [];

  constructor(
    private progressService: ProgressService,
    private planService: PlanService,
    private training: TrainingService,
    readonly text: TrainingText,
    private i18n: I18n
  ) {
    addIcons({ checkmarkCircle });
  }

  ionViewWillEnter() {
    this.load();
  }

  ionViewWillLeave() {
    this.chart?.destroy();
    this.chart = undefined;
  }

  load(done?: () => void) {
    this.loadError = false;
    this.sessionsPerWeek = this.planService.getCurrentPlan()?.details?.sessionsPerWeek ?? 0;
    this.dayLabels = this.i18n.t('home.weekdays').split(',');
    forkJoin({
      logs: this.progressService.recent(HISTORY_DAYS),
      strength: this.training.progress(STRENGTH_DAYS).pipe(catchError(() => of(null))),
    }).subscribe({
      next: ({ logs, strength }) => {
        this.weights = logs.filter(l => l.weightKg != null).map(l => ({ date: l.logDate, weight: Number(l.weightKg) }));
        this.latestWeight = this.weights.length > 0 ? this.weights[this.weights.length - 1].weight : null;
        this.weightChange =
          this.weights.length > 1 ? Math.round((this.weights[this.weights.length - 1].weight - this.weights[0].weight) * 10) / 10 : null;
        this.weeks = this.buildWeeks(logs);
        this.strength = strength;
        this.loading = false;
        done?.();
        setTimeout(() => this.drawWeightChart(), 50);
      },
      error: () => {
        this.loading = false;
        this.loadError = true;
        done?.();
      },
    });
  }

  refresh(event: CustomEvent) {
    this.load(() => (event.target as HTMLIonRefresherElement).complete());
  }

  get unit(): 'kg' | 'lb' {
    return this.strength?.unit ?? 'kg';
  }

  /** Body weight in the user's unit. */
  bodyWeight(kg: number): string {
    return this.unit === 'lb' ? String(Math.round(kg / 0.45359237)) : kg.toFixed(1);
  }

  get weightDelta(): string {
    if (this.weightChange === null) return '';
    const v = this.unit === 'lb' ? Math.round((this.weightChange / 0.45359237) * 10) / 10 : this.weightChange;
    return `${v > 0 ? '+' : ''}${v} ${this.unit}`;
  }

  firstWeighIn(): string {
    return this.weights.length ? this.i18n.date(new Date(this.weights[0].date + 'T12:00:00'), { month: 'short', day: 'numeric' }) : '';
  }

  latest(lift: LiftTrend): string {
    return displayLoad(lift.points[lift.points.length - 1].e1rmKg, this.unit);
  }

  /** A sparkline of a lift's estimated max, as SVG polyline points in a 100 × 28 box. */
  spark(lift: LiftTrend): string {
    const values = lift.points.map(p => p.e1rmKg);
    const min = Math.min(...values);
    const max = Math.max(...values);
    // At least 20% of the lift's level tall, so day-to-day noise on a flat lift stays a flat line.
    const range = Math.max(max - min, ((max + min) / 2) * 0.2, 1);
    const floor = (max + min) / 2 - range / 2;
    return values.map((v, i) => `${((i / Math.max(1, values.length - 1)) * 100).toFixed(1)},${(26 - ((v - floor) / range) * 24).toFixed(1)}`).join(' ');
  }

  /** The last few calendar weeks, newest first, with the days a workout was checked in. */
  private buildWeeks(logs: CheckIn[]): WeekRow[] {
    const done = new Set(logs.filter(l => l.completedWorkout).map(l => l.logDate));
    const today = new Date();
    const todayKey = localDateString(today);
    const rows: WeekRow[] = [];
    for (let w = 0; w < WEEKS_SHOWN; w++) {
      const sunday = new Date(today);
      sunday.setDate(today.getDate() - today.getDay() - 7 * w);
      const days: (boolean | null)[] = [];
      for (let d = 0; d < 7; d++) {
        const date = new Date(sunday);
        date.setDate(sunday.getDate() + d);
        const key = localDateString(date);
        days.push(key > todayKey ? null : done.has(key));
      }
      const saturday = new Date(sunday);
      saturday.setDate(sunday.getDate() + 6);
      const short = (x: Date) => this.i18n.date(x, { month: 'short', day: 'numeric' });
      rows.push({
        label: w === 0 ? this.i18n.t('home.thisWeek') : `${short(sunday)} – ${short(saturday)}`,
        days,
        completed: days.filter(d => d === true).length,
      });
    }
    return rows;
  }

  private drawWeightChart() {
    this.chart?.destroy();
    this.chart = undefined;
    if (!this.weightCanvas || this.weights.length < 2) return;
    const toUnit = (kg: number) => (this.unit === 'lb' ? Math.round(kg / 0.45359237) : kg);
    this.chart = new Chart(this.weightCanvas.nativeElement, {
      type: 'line',
      data: {
        labels: this.weights.map(w => w.date.slice(5)),
        datasets: [
          {
            data: this.weights.map(w => toUnit(w.weight)),
            borderColor: '#000',
            backgroundColor: 'rgba(0,0,0,0.04)',
            borderWidth: 2,
            pointRadius: 0,
            tension: 0.35,
            fill: true,
          },
        ],
      },
      options: {
        responsive: true,
        maintainAspectRatio: false,
        plugins: { legend: { display: false }, tooltip: { callbacks: { label: ctx => `${ctx.parsed.y} ${this.unit}` } } },
        scales: {
          x: { grid: { display: false }, ticks: { maxTicksLimit: 5, color: '#a6a6a6', font: { size: 11 } } },
          y: { grid: { color: '#f0f0f0' }, ticks: { maxTicksLimit: 4, color: '#a6a6a6', font: { size: 11 } } },
        },
      },
    });
  }
}
