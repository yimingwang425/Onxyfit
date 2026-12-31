import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { IonContent, IonIcon, IonSpinner, IonRouterLink } from '@ionic/angular/standalone';
import { addIcons } from 'ionicons';
import { chevronBack } from 'ionicons/icons';
import { firstValueFrom } from 'rxjs';
import { I18n, TPipe } from '../i18n/i18n.service';
import { AuthService } from '../services/auth';
import { UserProfileService } from '../services/user-profile';
import { ALLERGEN_OPTIONS } from '../services/dietary';
import { ADULT_AGE, HealthFlag, MIN_AGE, SafetyService, WeightLossOff, needsCare } from '../services/safety.service';
import { ConsentCheckComponent } from '../legal/consent-check.component';
import { PRIVACY_VERSION } from '../legal/legal';
import { AiConsentComponent } from '../safety/ai-consent.component';
import { HealthNoticeComponent } from '../safety/health-notice.component';
import { EQUIPMENT_PRESETS, JOINTS, TrainingService } from '../services/training.service';

type Step = 'goal' | 'body' | 'health' | 'ai' | 'activity' | 'training' | 'joints' | 'food';
type Place = 'gym' | 'home' | 'none';

const LB = 0.45359237;
const INCH = 2.54;

/**
 * First run, one question per screen: what the user wants, their body, whether they should ask a
 * doctor first, how active their days are, how they will train, what to work around, and how they eat. Everything the plan and the
 * training engine need, nothing they don't; about a minute, in the phone's language.
 */
@Component({
  selector: 'app-onboarding',
  templateUrl: 'onboarding.page.html',
  styleUrls: ['onboarding.page.scss'],
  standalone: true,
  imports: [CommonModule, FormsModule, IonContent, IonIcon, IonSpinner, TPipe, HealthNoticeComponent, AiConsentComponent, ConsentCheckComponent, IonRouterLink, RouterLink],
})
export class OnboardingPage {
  readonly steps: Step[] = ['goal', 'body', 'health', 'activity', 'training', 'joints', 'food', 'ai'];
  step = 0;

  goal: 'LOSE' | 'GAIN' | 'MAINTAIN' | null = null;
  readonly goals = ['LOSE', 'GAIN', 'MAINTAIN'] as const;

  name = localStorage.getItem('user_display_name') ?? '';
  sex: 'PROFILE_1' | 'PROFILE_2' | null = null;
  age: number | null = null;
  imperial = navigator.language === 'en-US';
  heightCm: number | null = null;
  feet: number | null = null;
  inches: number | null = null;
  weight: number | null = null;

  readonly minAge = MIN_AGE;
  health = new Set<HealthFlag>();

  activity: string | null = null;
  readonly activities = ['SEDENTARY', 'LIGHT', 'MODERATE', 'ACTIVE', 'VERY_ACTIVE'];

  place: Place = 'gym';
  readonly places: Place[] = ['gym', 'home', 'none'];
  days = 3;
  readonly dayOptions = [2, 3, 4, 5, 6];
  minutes = 45;
  readonly minuteOptions = [20, 30, 45, 60, 75, 90];
  experience = 1;

  injuries = new Set<string>();
  readonly joints = JOINTS;

  dietPref = 'BALANCED';
  readonly diets = ['BALANCED', 'HIGH_PROTEIN', 'VEGETARIAN', 'NO_PREFERENCE'];
  cookingEffort = 'SIMPLE';
  readonly cooking = ['MINIMAL', 'SIMPLE', 'ENTHUSIAST'];
  allergies = new Set<string>();
  readonly allergens = ALLERGEN_OPTIONS.map(o => o.value);
  dislikes = '';

  /** Agreeing to us using their health data, and to the AI model. Asked apart, and never ticked for them. */
  healthAgreed = false;
  aiAgreed = false;

  saving = false;
  error = '';

  constructor(
    private profiles: UserProfileService,
    private training: TrainingService,
    private safety: SafetyService,
    private auth: AuthService,
    private i18n: I18n,
    private router: Router
  ) {
    addIcons({ chevronBack });
  }

  get current(): Step {
    return this.steps[this.step];
  }

  /** Height in centimetres and weight in kilograms, whichever units were used. */
  get heightInCm(): number | null {
    if (!this.imperial) return this.heightCm;
    if (this.feet == null) return null;
    return Math.round((this.feet * 12 + (this.inches ?? 0)) * INCH);
  }

  get weightInKg(): number | null {
    if (this.weight == null) return null;
    return this.imperial ? Math.round(this.weight * LB * 10) / 10 : this.weight;
  }

  get bodyValid(): boolean {
    const h = this.heightInCm;
    const w = this.weightInKg;
    return !!this.sex && this.age != null && this.age >= MIN_AGE && this.age <= 100 && h != null && h >= 120 && h <= 230 && w != null && w >= 30 && w <= 300;
  }

  /** Why this user's plan won't cut calories, if it won't; the server decides the same way. */
  get weightLossOff(): WeightLossOff | null {
    if (this.age != null && this.age < ADULT_AGE) return 'AGE';
    if (needsCare(this.health)) return 'CARE';
    const h = this.heightInCm;
    const w = this.weightInKg;
    return h && w && w / (h / 100) ** 2 < 18.5 ? 'UNDERWEIGHT' : null;
  }

  get canContinue(): boolean {
    switch (this.current) {
      case 'goal':
        return !!this.goal;
      case 'body':
        return this.bodyValid && this.healthAgreed;
      case 'activity':
        return !!this.activity;
      default:
        return true;
    }
  }

  /** Switching units keeps what was typed, converted. */
  setImperial(imperial: boolean) {
    if (imperial === this.imperial) return;
    const h = this.heightInCm;
    const w = this.weightInKg;
    this.imperial = imperial;
    if (imperial) {
      if (h != null) {
        const totalInches = Math.round(h / INCH);
        this.feet = Math.floor(totalInches / 12);
        this.inches = totalInches % 12;
      }
      this.weight = w != null ? Math.round(w / LB) : null;
    } else {
      this.heightCm = h;
      this.weight = w;
    }
  }

  toggle(set: Set<string>, value: string) {
    if (set.has(value)) set.delete(value);
    else set.add(value);
  }

  back() {
    if (this.step > 0) this.step--;
  }

  /** @param ai the answer on the last screen: whether their data may go to the AI model */
  next(ai = false) {
    if (!this.canContinue) return;
    if (this.current === 'health' && this.weightLossOff && this.goal === 'LOSE') this.goal = 'MAINTAIN';
    if (this.step < this.steps.length - 1) {
      this.step++;
      return;
    }
    this.finish(ai);
  }

  private async finish(ai: boolean) {
    this.saving = true;
    this.error = '';
    try {
      const account = await firstValueFrom(this.auth.identity());
      const existing = await firstValueFrom(this.profiles.getProfileData()).catch(() => null);
      const current = Array.isArray(existing) && existing.length ? existing[0] : {};
      const name = this.name.trim();
      if (name) localStorage.setItem('user_display_name', name);
      await firstValueFrom(
        this.profiles.saveProfile({
          ...current,
          age: this.age!,
          heightCm: this.heightInCm!,
          weightKg: this.weightInKg!,
          activityLevel: this.activity as any,
          goal: this.goal!,
          dietPref: this.dietPref as any,
          metabolicProfile: this.sex!,
          cookingEffort: this.cookingEffort as any,
          allergies: [...this.allergies].join(','),
          foodDislikes: this.dislikes.trim(),
          healthConsent: PRIVACY_VERSION,
          locale: this.i18n.lang(),
          user: { id: account.id, login: account.login },
          createdAt: current.createdAt ?? new Date().toISOString(),
        })
      );
      await firstValueFrom(this.safety.update({ care: needsCare(this.health), aiConsent: ai }));
      await firstValueFrom(
        this.training.saveSetup({
          days: this.days,
          minutes: this.minutes,
          equipment: EQUIPMENT_PRESETS[this.place],
          experience: this.experience,
          injuries: [...this.injuries],
          unit: this.imperial ? 'lb' : 'kg',
        })
      );
      localStorage.removeItem('user_profile');
      window.dispatchEvent(new CustomEvent('profile-updated'));
      await this.router.navigateByUrl('/tabs/tab1', { replaceUrl: true });
    } catch {
      this.error = this.i18n.t('common.notSavedMessage');
    } finally {
      this.saving = false;
    }
  }

}
