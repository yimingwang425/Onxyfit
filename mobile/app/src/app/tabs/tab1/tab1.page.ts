import { Component, ElementRef, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { Router, RouterLink } from '@angular/router';
import { IonContent, IonIcon } from '@ionic/angular/standalone';
import { AlertController } from '@ionic/angular';
import { addIcons } from 'ionicons';
import {
  barbellOutline,
  cameraOutline,
  chatbubbleEllipsesOutline,
  checkmark,
  checkmarkCircle,
  chevronForward,
  moonOutline,
  receiptOutline,
  restaurantOutline,
  scaleOutline,
  sparklesOutline,
  micOutline,
} from 'ionicons/icons';
import { Listener } from '../../voice/listener';
import { UserProfileService } from '../../services/user-profile';
import { PlanService } from '../../services/plan.service';
import { CheckIn, Mood, ProgressService, localDateString } from '../../services/progress.service';
import { CoachNudge, CoachService } from '../../services/coach.service';
import { FoodDay, FoodLogService, MealSlot, slotForNow } from '../../services/food-log.service';
import { MealPlanService } from '../../services/meal-plan';
import { TrainingService } from '../../services/training.service';
import { ArcComponent } from '../../components/arc/arc.component';
import { MoveDemoComponent } from '../../training/demo/move-demo.component';
import { Safety, SafetyService, cleared } from '../../services/safety.service';
import { ReviewService, ReviewView } from '../../services/review.service';
import { ReviewText } from '../../review/review-text';
import { I18n, TPipe } from '../../i18n/i18n.service';

/** A planned meal of today, and whether it has been dealt with (logged, or logged as skipped). */
interface TodayMeal {
  slot: MealSlot;
  name: string;
  kcal: number;
  logged: boolean;
}

/** The day's meals in the order they are eaten. */
const MEAL_ORDER: MealSlot[] = ['breakfast', 'lunch', 'snack', 'dinner'];

import { MeButtonComponent } from '../../components/me-button/me-button.component';
import { SquadArriveComponent } from '../../squad/arrive.component';
import { SquadService } from '../../services/squad.service';
import { SquadNoteComponent } from '../../squad/note.component';
@Component({
  selector: 'app-tab1',
  templateUrl: 'tab1.page.html',
  styleUrls: ['tab1.page.scss'],
  standalone: true,
  imports: [CommonModule, RouterLink, IonContent, IonIcon, TPipe, ArcComponent, MoveDemoComponent, MeButtonComponent, SquadArriveComponent, SquadNoteComponent],
})
export class Tab1Page {
  @ViewChild('sparklineCanvas') private sparklineCanvas: ElementRef | undefined;

  username = '';
  greeting = '';
  todayLabel = '';

  hasPlan = false;
  /** Last week's review and this week's focus; null until loaded. */
  review: ReviewView | null = null;
  /** This week's sessions were made lighter because the user reported being run down. */
  recoveryWeek = false;
  restoringVolume = false;

  todayIsTrainingDay = false;
  workoutDoneToday = false;
  sessionTitle = '';
  exerciseCount = 0;
  sessionMinutes = 0;
  /** The exercise shown moving on today's card. */
  firstExercise: { id: string; tempo: [number, number, number] | null; muscles: string[] } | null = null;

  /** What was logged as eaten today, against the plan's targets; null until loaded. */
  foodToday: FoodDay | null = null;
  todaysMeals: TodayMeal[] = [];
  nextMeal: TodayMeal | null = null;
  loggingMeal = false;

  readonly moods: Mood[] = ['Energetic', 'Neutral', 'Tired', 'Stressed'];
  currentMood: Mood | null = null;

  weightHistory: { date: string; weight: number }[] = [];
  currentWeight = '';

  progressData = { completed: 0, total: 0 };
  weekDays: { label: string; training: boolean; done: boolean }[] = [];
  weekDayToday = new Date().getDay();

  /** Shown once, the first time the user reaches the home screen. */
  showCoachIntro = false;
  readonly abilities = [0, 1, 2, 3];
  /** Something the coach would raise today, from fixed rules on the server. */
  nudge: CoachNudge | null = null;

  /** Check-ins of the last weeks, oldest first. */
  private checkIns: CheckIn[] = [];

  readonly canListen: boolean;

  constructor(
    private alertCtrl: AlertController,
    private userProfileService: UserProfileService,
    private planService: PlanService,
    private progressService: ProgressService,
    private coachService: CoachService,
    private squad: SquadService,
    private foodLog: FoodLogService,
    private meals: MealPlanService,
    private training: TrainingService,
    private safety: SafetyService,
    private i18n: I18n,
    private router: Router,
    private reviews: ReviewService,
    readonly reviewText: ReviewText,
    listener: Listener
  ) {
    this.canListen = listener.supported;
    addIcons({
      barbellOutline,
      cameraOutline,
      receiptOutline,
      chatbubbleEllipsesOutline,
      checkmark,
      checkmarkCircle,
      chevronForward,
      micOutline,
      moonOutline,
      restaurantOutline,
      scaleOutline,
      sparklesOutline,
    });
  }

  ionViewWillEnter() {
    this.username = localStorage.getItem('user_display_name') || localStorage.getItem('registered_email')?.split('@')[0] || '';
    const now = new Date();
    const h = now.getHours();
    const key = h < 12 ? 'home.morning' : h < 18 ? 'home.afternoon' : 'home.evening';
    // Without a name the greeting ends at the comma: "Good morning", "早上好"
    this.greeting = this.i18n.t(key, { name: this.username }).replace(/[,，]\s*$/, '');
    this.todayLabel = this.i18n.date(now, { weekday: 'long', month: 'long', day: 'numeric' });
    this.weekDayToday = now.getDay();
    this.showCoachIntro = !localStorage.getItem('coach_intro_seen');

    // who has not read the health notice, or not agreed to the current terms and privacy policy, does so now
    const check = (s: Safety | null) => {
      if (s && !cleared(s)) this.router.navigate(['/safety']);
    };
    const known = this.safety.state();
    if (known) check(known);
    else this.safety.load().subscribe({ next: check, error: () => {} });
    this.loadWeightFromProfile();
    this.loadPlanAndCheckIns();
    this.loadNudge();
    this.loadFoodToday();
    this.loadTrainingToday();
    this.loadReview();
    this.squad.refreshUnread().subscribe({ error: () => undefined });
  }

  /** Also after something is logged here, which may count toward the week's focus. */
  private loadReview() {
    this.reviews.get().subscribe({ next: (view) => (this.review = view), error: () => {} });
  }

  /** Today's session as the training engine has it: what it is, how long, and whether it's done. */
  private loadTrainingToday() {
    this.training.day().subscribe({
      next: (day) => {
        this.todayIsTrainingDay = day.training;
        this.sessionTitle = this.i18n.t('session.' + day.session);
        this.exerciseCount = day.exercises.length;
        this.sessionMinutes = day.minutes;
        if (day.completed) this.workoutDoneToday = true;
        const first = day.exercises[0];
        if (!first) {
          this.firstExercise = null;
        } else if (first.id !== this.firstExercise?.id) {
          const id = first.id;
          this.training.guides([id]).subscribe({
            next: (g) => (this.firstExercise = { id, tempo: g[id]?.tempo ?? null, muscles: g[id]?.target ?? [] }),
            error: () => (this.firstExercise = { id, tempo: null, muscles: [] }),
          });
        }
      },
      error: () => {},
    });
  }

  startWorkout() {
    this.router.navigate(['/workout']);
  }

  ionViewDidEnter() {
    this.drawSparkline();
  }

  percent(eaten: number, target: number | undefined): number {
    return target && target > 0 ? Math.min(100, Math.round((eaten / target) * 100)) : 0;
  }

  openCoach() {
    this.router.navigate(['/coach']);
  }

  /** Say it to the coach instead of typing. */
  talk() {
    this.router.navigate(['/coach'], { queryParams: { talk: 1 } });
  }

  openFood() {
    this.router.navigate(['/food']);
  }

  // ------------------------------------------------------------------ plan

  /** Pull this week's plan and the user's check-ins from the server, then refresh what depends on them. */
  private loadPlanAndCheckIns() {
    this.applyPlan();
    this.planService.syncFromServer().subscribe({ next: () => this.applyPlan(), error: () => {} });

    this.progressService.recent(90).subscribe({
      next: (logs) => {
        this.checkIns = logs;
        const todays = logs.find((l) => l.logDate === localDateString());
        this.workoutDoneToday = !!todays?.completedWorkout;
        this.currentMood = (todays?.mood as Mood) ?? null;
        const weights = logs.filter((l) => l.weightKg != null).map((l) => ({ date: l.logDate, weight: Number(l.weightKg) }));
        if (weights.length > 0) {
          this.weightHistory = weights.slice(-30);
          this.currentWeight = weights[weights.length - 1].weight.toFixed(1);
        }
        this.updateWeek();
        setTimeout(() => this.drawSparkline(), 50);
      },
      error: () => {},
    });
  }

  private applyPlan() {
    const plan = this.planService.getCurrentPlan();
    this.hasPlan = !!plan;
    this.recoveryWeek = !!plan?.details?.recoveryWeek;
    const dow = new Date().getDay();
    this.todayIsTrainingDay = this.trainingDays()[dow] ?? false;
    if (plan && this.todayIsTrainingDay && !this.sessionTitle) {
      this.sessionTitle = this.i18n.t('session.' + (plan.details?.days?.[dow]?.session ?? 'FullBody'));
    }
    this.todaysMeals =
      plan?.mealPlanJson
        ? (() => {
            const day = this.meals.buildPlanFromAI(plan, dow);
            if (day.unavailable) return [];
            return MEAL_ORDER.filter((slot) => day[slot]?.name).map((slot) => ({
              slot,
              name: day[slot].name,
              kcal: Math.round(day[slot].calories),
              logged: false,
            }));
          })()
        : [];
    this.markLoggedMeals();
    this.updateWeek();
  }

  /** Which days of the week (0 = Sunday) have a training session in the current plan. */
  private trainingDays(): boolean[] {
    const plan = this.planService.getCurrentPlan();
    if (!plan) return [];
    if (plan.details?.days?.length === 7) {
      return plan.details.days.map((d) => d.training);
    }
    const schedules: Record<string, boolean[]> = {
      PPL: [false, true, true, true, true, true, false],
      UPPER_LOWER: [false, true, true, true, true, false, false],
      FBW: [false, true, false, true, false, true, false],
    };
    return schedules[plan.workoutType || 'FBW'] || schedules['FBW'];
  }

  /** This week's training days and the ones checked in as done, Sunday to Saturday. */
  private updateWeek() {
    const training = this.trainingDays();
    const labels = this.i18n.t('home.weekdays').split(',');
    const today = new Date();
    this.weekDays = labels.map((label, dow) => {
      const date = new Date(today);
      date.setDate(today.getDate() - (today.getDay() - dow));
      const key = localDateString(date);
      const done = dow <= today.getDay() && this.checkIns.some((c) => c.logDate === key && c.completedWorkout);
      return { label, training: !!training[dow], done };
    });
    this.progressData = {
      completed: this.weekDays.filter((d) => d.done).length,
      total: this.weekDays.filter((d) => d.training).length,
    };
  }

  /** The user would rather train as usual than take the lighter week. */
  keepUsualVolume() {
    if (this.restoringVolume) return;
    this.restoringVolume = true;
    this.planService.keepUsualTrainingVolume().subscribe({
      next: () => {
        this.restoringVolume = false;
        this.applyPlan();
      },
      error: () => {
        this.restoringVolume = false;
        this.showSaveError();
      },
    });
  }

  // ------------------------------------------------------------------ food

  private loadFoodToday() {
    this.foodLog.day().subscribe({
      next: (day) => {
        this.foodToday = day;
        this.markLoggedMeals();
      },
      error: () => (this.foodToday = null),
    });
  }

  /**
   * Ticks off the planned meals that have an entry, and picks the next one: the first meal not yet
   * dealt with from the current time of day on. Earlier meals that weren't logged count as eaten
   * as planned, so they are not offered again.
   */
  private markLoggedMeals() {
    const slots = new Set((this.foodToday?.entries ?? []).map((e) => e.slot));
    this.todaysMeals = this.todaysMeals.map((m) => ({ ...m, logged: slots.has(m.slot) }));
    const from = MEAL_ORDER.indexOf(slotForNow());
    this.nextMeal = this.todaysMeals.find((m) => !m.logged && MEAL_ORDER.indexOf(m.slot) >= from) ?? null;
  }

  /** One tap: the planned meal was eaten as planned. */
  logMeal(slot: MealSlot) {
    if (this.loggingMeal) return;
    this.loggingMeal = true;
    this.foodLog.logPlanned(slot).subscribe({
      next: () => {
        this.loggingMeal = false;
        this.loadFoodToday();
        this.loadReview();
      },
      error: () => {
        this.loggingMeal = false;
        this.showSaveError();
      },
    });
  }

  // ------------------------------------------------------------------ check-ins

  toggleWorkoutDone() {
    const done = !this.workoutDoneToday;
    this.progressService.checkIn({ completedWorkout: done }).subscribe({
      next: (log) => {
        this.workoutDoneToday = log.completedWorkout;
        this.upsertCheckIn(log);
        this.updateWeek();
        this.loadReview();
      },
      error: () => this.showSaveError(),
    });
  }

  /** On the server the mood feeds the plan: tired or stressed before training offers a lighter session. */
  setMood(mood: Mood) {
    const previous = this.currentMood;
    this.currentMood = mood;
    this.progressService.checkIn({ mood }).subscribe({
      next: (log) => this.upsertCheckIn(log),
      error: () => {
        this.currentMood = previous;
        this.showSaveError();
      },
    });
  }

  async logWeight() {
    const alert = await this.alertCtrl.create({
      header: this.i18n.t('weight.title'),
      message: this.i18n.t('weight.message'),
      inputs: [{ name: 'weight', type: 'number', min: 20, max: 400, placeholder: 'kg', value: this.currentWeight || '' }],
      buttons: [
        { text: this.i18n.t('common.cancel') },
        {
          text: this.i18n.t('common.save'),
          handler: (data: { weight: string }) => {
            const weight = Math.round(parseFloat(data.weight) * 10) / 10;
            if (isNaN(weight) || weight < 20 || weight > 400) return false;
            this.progressService.checkIn({ weightKg: weight }).subscribe({
              next: (log) => {
                this.upsertCheckIn(log);
                this.loadReview();
                this.weightHistory = [...this.weightHistory.filter((e) => e.date !== log.logDate), { date: log.logDate, weight }].slice(-30);
                this.currentWeight = weight.toFixed(1);
                setTimeout(() => this.drawSparkline(), 50);
              },
              error: () => this.showSaveError(),
            });
            return true;
          },
        },
      ],
    });
    await alert.present();
  }

  /** Until there are weigh-ins, the weight from the profile. */
  private loadWeightFromProfile() {
    this.userProfileService.getProfileData().subscribe({
      next: (data: any) => {
        const profile = Array.isArray(data) && data.length > 0 ? data[0] : data;
        const w = parseFloat(profile?.weightKg);
        if (!this.currentWeight && !isNaN(w) && w > 0) this.currentWeight = w.toFixed(1);
      },
      error: () => {},
    });
  }

  private upsertCheckIn(log: CheckIn) {
    this.checkIns = [...this.checkIns.filter((c) => c.logDate !== log.logDate), log];
  }

  private async showSaveError() {
    const alert = await this.alertCtrl.create({
      header: this.i18n.t('common.notSaved'),
      message: this.i18n.t('common.notSavedMessage'),
      buttons: [this.i18n.t('common.ok')],
    });
    await alert.present();
  }

  // ------------------------------------------------------------------ coach

  closeCoachIntro() {
    this.showCoachIntro = false;
    localStorage.setItem('coach_intro_seen', '1');
  }

  private loadNudge() {
    this.coachService.nudge().subscribe({
      next: (nudge) => (this.nudge = nudge && localStorage.getItem('coach_nudge_dismissed') !== nudge.id ? nudge : null),
      error: () => (this.nudge = null),
    });
  }

  /** Answer the coach's question by tapping one of the suggested replies. */
  answerNudge(text: string) {
    this.dismissNudge();
    this.router.navigate(['/coach'], { queryParams: { say: text } });
  }

  dismissNudge() {
    if (this.nudge) localStorage.setItem('coach_nudge_dismissed', this.nudge.id);
    this.nudge = null;
  }

  // ------------------------------------------------------------------ sparkline

  /** The last weigh-ins as a small line, latest point marked. */
  private drawSparkline() {
    if (!this.sparklineCanvas || this.weightHistory.length < 2) return;
    const canvas = this.sparklineCanvas.nativeElement as HTMLCanvasElement;
    const rect = canvas.getBoundingClientRect();
    if (rect.width === 0) return;
    const dpr = window.devicePixelRatio || 1;
    canvas.width = rect.width * dpr;
    canvas.height = rect.height * dpr;
    const ctx = canvas.getContext('2d');
    if (!ctx) return;
    ctx.scale(dpr, dpr);
    const w = rect.width, h = rect.height, pad = 3;
    const weights = this.weightHistory.map((e) => e.weight);
    const min = Math.min(...weights), max = Math.max(...weights);
    const range = max - min || 1;
    const points = weights.map((v, i) => ({
      x: pad + (i / (weights.length - 1)) * (w - pad * 2),
      y: pad + (1 - (v - min) / range) * (h - pad * 2),
    }));
    ctx.beginPath();
    points.forEach((p, i) => (i === 0 ? ctx.moveTo(p.x, p.y) : ctx.lineTo(p.x, p.y)));
    ctx.strokeStyle = '#000';
    ctx.lineWidth = 1.5;
    ctx.lineJoin = 'round';
    ctx.stroke();
    const last = points[points.length - 1];
    ctx.beginPath();
    ctx.arc(last.x, last.y, 2.5, 0, Math.PI * 2);
    ctx.fillStyle = '#000';
    ctx.fill();
  }
}
