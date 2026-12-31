import { Component, ElementRef, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink } from '@angular/router';
import { AlertController, IonContent, IonIcon, IonRefresher, IonRefresherContent, IonSpinner } from '@ionic/angular/standalone';
import { addIcons } from 'ionicons';
import { checkmarkCircle, chevronForward } from 'ionicons/icons';
import { Chart } from 'chart.js/auto';
import { forkJoin, of } from 'rxjs';
import { catchError } from 'rxjs/operators';
import { BodyTrend, CheckIn, ProgressService, localDateString } from '../services/progress.service';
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
const KG_PER_LB = 0.45359237;
const CM_PER_IN = 2.54;

/**
 * Is it working: the weight trend (the scale with the daily water swings filtered out), the
 * maintenance the scale and food log say the user really has, the waist, strength lift by lift,
 * and workouts week by week.
 */
import { MeButtonComponent } from '../components/me-button/me-button.component';
@Component({
  selector: 'app-progress',
  templateUrl: './progress.page.html',
  styleUrls: ['./progress.page.scss'],
  standalone: true,
  imports: [CommonModule, RouterLink, IonContent, IonSpinner, IonIcon, IonRefresher, IonRefresherContent, TPipe, MeButtonComponent],
})
export class ProgressPage {
  @ViewChild('weightCanvas') private weightCanvas?: ElementRef<HTMLCanvasElement>;
  private chart?: Chart;

  loading = true;
  loadError = false;

  trend: BodyTrend | null = null;

  strength: StrengthProgress | null = null;

  weeks: WeekRow[] = [];
  sessionsPerWeek = 0;
  dayLabels: string[] = [];

  constructor(
    private progressService: ProgressService,
    private planService: PlanService,
    private training: TrainingService,
    readonly text: TrainingText,
    readonly i18n: I18n,
    private alertCtrl: AlertController
  ) {
    addIcons({ checkmarkCircle, chevronForward });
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
      trend: this.progressService.trend().pipe(catchError(() => of(null))),
    }).subscribe({
      next: ({ logs, strength, trend }) => {
        this.trend = trend;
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
    return this.unit === 'lb' ? String(Math.round(kg / KG_PER_LB)) : kg.toFixed(1);
  }

  get weighIns(): number {
    return this.trend?.points.filter(p => p.weightKg != null).length ?? 0;
  }

  /** "−0.4 kg a week", in the user's unit. */
  get weeklyChange(): string {
    const kg = this.trend?.weeklyChangeKg;
    if (kg == null) return '';
    const v = this.unit === 'lb' ? kg / KG_PER_LB : kg;
    const shown = Math.abs(v) < 0.05 ? '0' : `${v > 0 ? '+' : '−'}${Math.abs(v).toFixed(1)}`;
    return this.i18n.t('prog.perWeek', { delta: shown, unit: this.unit });
  }

  /** How far intake was from target on the logged days, as a signed kcal figure. */
  get intakeGap(): number | null {
    const t = this.trend;
    if (!t || t.loggedAvgKcal == null || t.targetAvgKcal == null || t.loggedDays < 3) return null;
    return t.loggedAvgKcal - t.targetAvgKcal;
  }

  kcal(n: number | null | undefined): string {
    return n == null ? '' : n.toLocaleString(this.i18n.lang() === 'zh' ? 'zh-CN' : 'en-US');
  }

  abs(n: number): number {
    return Math.abs(n);
  }

  // ------------------------------------------------------------------ waist

  get waistUnit(): 'cm' | 'in' {
    return this.unit === 'lb' ? 'in' : 'cm';
  }

  waistShown(cm: number): string {
    return this.waistUnit === 'in' ? (cm / CM_PER_IN).toFixed(1) : cm.toFixed(1);
  }

  get latestWaist(): number | null {
    const w = this.trend?.waist ?? [];
    return w.length ? w[w.length - 1].cm : null;
  }

  get waistChange(): string {
    const cm = this.trend?.waistChangeCm;
    if (cm == null) return '';
    const v = this.waistUnit === 'in' ? cm / CM_PER_IN : cm;
    return `${v > 0 ? '+' : v < 0 ? '−' : ''}${Math.abs(v).toFixed(1)} ${this.waistUnit}`;
  }

  /** The waist measurements as SVG polyline points in a 100 × 28 box. */
  waistSpark(): string {
    const values = (this.trend?.waist ?? []).map(w => w.cm);
    if (values.length < 2) return '';
    const min = Math.min(...values);
    const max = Math.max(...values);
    const range = Math.max(max - min, 3);
    const floor = (max + min) / 2 - range / 2;
    return values.map((v, i) => `${((i / (values.length - 1)) * 100).toFixed(1)},${(26 - ((v - floor) / range) * 24).toFixed(1)}`).join(' ');
  }

  async logWaist() {
    const unit = this.waistUnit;
    const last = this.latestWaist;
    const alert = await this.alertCtrl.create({
      header: this.i18n.t('waist.title'),
      message: this.i18n.t('waist.message'),
      inputs: [{ name: 'waist', type: 'number', placeholder: unit, value: last != null ? this.waistShown(last) : '' }],
      buttons: [
        { text: this.i18n.t('common.cancel') },
        {
          text: this.i18n.t('common.save'),
          handler: (data: { waist: string }) => {
            const value = parseFloat(data.waist);
            const cm = Math.round((unit === 'in' ? value * CM_PER_IN : value) * 10) / 10;
            if (isNaN(cm) || cm < 40 || cm > 250) return false;
            this.progressService.checkIn({ waistCm: cm }).subscribe({
              next: () => this.load(),
              error: () => this.saveError(),
            });
            return true;
          },
        },
      ],
    });
    await alert.present();
  }

  private async saveError() {
    const alert = await this.alertCtrl.create({ message: this.i18n.t('prog.saveError'), buttons: [this.i18n.t('common.ok')] });
    await alert.present();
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

  /** The band the estimate of what this person burns has been in, narrowing plan by plan; null before the second plan. */
  get learning() {
    const now = this.trend?.expenditureKcal;
    const points: { maintenanceKcal: number; sdKcal: number }[] = [...(this.trend?.learning ?? [])];
    if (points.length < 2 || now == null) return null;
    points.push({ maintenanceKcal: now, sdKcal: this.trend?.expenditureSdKcal ?? 0 }); // the number shown above

    const low = Math.min(...points.map(p => p.maintenanceKcal - p.sdKcal));
    const high = Math.max(...points.map(p => p.maintenanceKcal + p.sdKcal));
    const x = (i: number) => Math.round((i / (points.length - 1)) * 314);
    const y = (v: number) => Math.round(4 + ((high - v) / Math.max(1, high - low)) * 88);
    const at = (f: (p: (typeof points)[0]) => number) => points.map((p, i) => `${x(i)},${y(f(p))}`);
    const last = points[points.length - 1];
    const ten = (v: number) => Math.round(v / 10) * 10;
    const recent = (this.trend?.points ?? []).slice(-28);
    return {
      band: [...at(p => p.maintenanceKcal + p.sdKcal), ...at(p => p.maintenanceKcal - p.sdKcal).reverse()].join(' '),
      line: at(p => p.maintenanceKcal).join(' '),
      formulaY: y(points[0].maintenanceKcal),
      endX: x(points.length - 1),
      endY: y(last.maintenanceKcal),
      first: ten(points[0].sdKcal),
      last: ten(last.sdKcal),
      weeks: points.length,
      sparse: recent.filter(p => p.weightKg != null).length < (recent.length / 7) * 2.5,
    };
  }

  private drawWeightChart() {
    this.chart?.destroy();
    this.chart = undefined;
    const points = this.trend?.points ?? [];
    if (!this.weightCanvas || this.weighIns < 2) return;
    const toUnit = (kg: number) => (this.unit === 'lb' ? Math.round((kg / KG_PER_LB) * 10) / 10 : kg);
    const scaleLabel = this.i18n.t('prog.scale');
    const trendLabel = this.i18n.t('prog.trend');
    this.chart = new Chart(this.weightCanvas.nativeElement, {
      type: 'line',
      data: {
        labels: points.map(p => this.i18n.date(new Date(p.date + 'T12:00:00'), { month: 'numeric', day: 'numeric' })),
        datasets: [
          {
            label: trendLabel,
            data: points.map(p => toUnit(p.trendKg)),
            borderColor: '#000',
            backgroundColor: 'rgba(0,0,0,0.04)',
            borderWidth: 2,
            pointRadius: 0,
            tension: 0.3,
            fill: true,
            order: 2,
          },
          {
            label: scaleLabel,
            data: points.map(p => (p.weightKg == null ? null : toUnit(p.weightKg))),
            showLine: false,
            pointRadius: 2.5,
            pointBackgroundColor: '#a6a6a6',
            pointBorderWidth: 0,
            order: 1,
          },
        ],
      },
      options: {
        responsive: true,
        maintainAspectRatio: false,
        interaction: { mode: 'index', intersect: false },
        plugins: {
          legend: { display: false },
          tooltip: {
            filter: item => item.parsed.y != null,
            callbacks: { label: ctx => `${ctx.dataset.label} ${ctx.parsed.y} ${this.unit}` },
          },
        },
        scales: {
          x: { grid: { display: false }, ticks: { maxTicksLimit: 5, color: '#a6a6a6', font: { size: 11 } } },
          y: { grid: { color: '#f0f0f0' }, ticks: { maxTicksLimit: 4, color: '#a6a6a6', font: { size: 11 } } },
        },
      },
    });
  }
}
