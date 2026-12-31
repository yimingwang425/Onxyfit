import { Component, OnInit, inject } from '@angular/core';
import { I18n, TPipe } from '../../i18n/i18n.service';
import {
  IonHeader, 
  IonToolbar, 
  IonTitle, 
  IonContent,
  IonItem, 
  IonLabel, 
  IonInput, 
  IonSelect, 
  IonSelectOption,
  IonButton, 
  IonSpinner, 
  IonText, 
  IonIcon,
  IonBackButton, 
  IonButtons, 
  IonNote,
  NavController
} from '@ionic/angular/standalone';
import { AlertController } from '@ionic/angular';
import { CommonModule } from '@angular/common';
import { ReactiveFormsModule, FormBuilder, Validators } from '@angular/forms';
import { Router, ActivatedRoute } from '@angular/router';
import { UserProfileService } from '../../services/user-profile';
import { ADULT_AGE, MIN_AGE, SafetyService } from '../../services/safety.service';
import { AuthService } from '../../services/auth';
import { PlanService } from '../../services/plan.service';
import { ALLERGEN_OPTIONS, COOKING_EFFORT_OPTIONS, parseAllergies } from '../../services/dietary';
import { addIcons } from 'ionicons';
import { informationCircleOutline } from 'ionicons/icons';
import { firstValueFrom } from 'rxjs';

@Component({
  selector: 'app-user-profile-setup',
  templateUrl: './user-profile-setup.page.html',
  styleUrls: ['./user-profile-setup.page.scss'],
  standalone: true,
  imports: [TPipe, 
    IonIcon, 
    IonHeader, 
    IonToolbar, 
    IonTitle, 
    IonContent,
    IonItem, 
    IonLabel, 
    IonInput, 
    IonSelect, 
    IonSelectOption,
    IonButton,
     IonSpinner, 
     IonText,
    CommonModule, 
    ReactiveFormsModule,
    IonBackButton, 
    IonButtons, 
    IonNote
  ]
})
export class UserProfileSetupPage implements OnInit {
  readonly i18n = inject(I18n);
  form = this.fb.group({
    displayName: [''],
    age: [null as number | null, [Validators.required, Validators.min(MIN_AGE), Validators.max(100)]],
    heightCm: [null as number | null, [Validators.required, Validators.min(80), Validators.max(380)]],
    weightKg: [null as number | null, [Validators.required, Validators.min(10)]],
    activityLevel: [null as string | null, [Validators.required]],
    goal: [null as string | null, [Validators.required]],
    dietPref: [null as string | null, [Validators.required]],
    metabolicProfile: [null as string | null, [Validators.required]],
    cookingEffort: ['SIMPLE' as string],
    allergies: [[] as string[]],
    foodDislikes: ['', [Validators.maxLength(200)]]
  });

  loading = false;
  error = '';
  public returnFrom: string | null = null;

  private fullProfile: any = {};

  readonly activityOptions = ['SEDENTARY', 'LIGHT', 'MODERATE', 'ACTIVE', 'VERY_ACTIVE'];
  /** Losing weight is left out where the server would not plan for it anyway (see SafeGoal). */
  get goalOptions(): string[] {
    const age = Number(this.form.value.age);
    const care = this.safety.state()?.care;
    return (age && age < ADULT_AGE) || care ? ['MAINTAIN', 'GAIN'] : ['LOSE', 'MAINTAIN', 'GAIN'];
  }
  readonly dietOptions = ['BALANCED', 'HIGH_PROTEIN', 'VEGETARIAN', 'NO_PREFERENCE'];

  cookingOptions = COOKING_EFFORT_OPTIONS;
  allergenOptions = ALLERGEN_OPTIONS;

  metabolicOptions = [
    { value: 'PROFILE_1', label: 'ob.male' },
    { value: 'PROFILE_2', label: 'ob.female' }
  ];

  constructor(
    private fb: FormBuilder,
    private userProfileService: UserProfileService,
    private safety: SafetyService,
    private authService: AuthService,
    private planService: PlanService,
    private router: Router,
    private route: ActivatedRoute,
    private alertCtrl: AlertController,
    private navCtrl: NavController
  ) {
    addIcons({ informationCircleOutline });
  }

  get f() {
    return this.form.controls;
  }

  ngOnInit(): void {
    this.returnFrom = this.route.snapshot.queryParamMap.get('from');
    this.loadExistingData();
    this.safety.load().subscribe({ error: () => undefined });
  }

  loadExistingData() {
    const savedName = localStorage.getItem('user_display_name');
    if (savedName) {
      this.form.patchValue({ displayName: savedName });
    }

    this.userProfileService.getProfileData().subscribe({
      next: (data: any) => {
        if (Array.isArray(data) && data.length > 0) {
          const profile = data[0];
          this.fullProfile = profile;
          console.log('Successfully loaded Profile from the backend', profile);
          this.patchForm(profile);
        } else {
          // no profile yet: onboarding makes the first one, with the consents it needs
          this.router.navigateByUrl('/onboarding', { replaceUrl: true });
        }
      },
      error: () => {
        this.loadFromLocal();
      }
    });
  }

  private loadFromLocal() {
    const raw = localStorage.getItem('user_profile');
    if (raw) {
      try {
        const obj = JSON.parse(raw);
        this.fullProfile = obj;
        this.patchForm(obj);
      } catch (e) {
        console.error('Error parsing local profile', e);
      }
    }
  }

  private patchForm(obj: any) {
    this.form.patchValue({
      age: obj.age ?? null,
      heightCm: obj.heightCm ?? null,
      weightKg: obj.weightKg ?? null,
      activityLevel: obj.activityLevel ?? null,
      goal: obj.goal ?? null,
      dietPref: obj.dietPref ?? null,
      metabolicProfile: obj.metabolicProfile ?? null,
      cookingEffort: obj.cookingEffort ?? 'SIMPLE',
      allergies: parseAllergies(obj.allergies),
      foodDislikes: obj.foodDislikes ?? ''
    });
  }

  async openMetabolicInfo() {
    const alert = await this.alertCtrl.create({
      header: this.i18n.t('ps.sexTitle'),
      message: this.i18n.t('ps.sexMsg'),
      buttons: [this.i18n.t('common.ok')]
    });
    await alert.present();
  }

  async submit() {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }

    this.loading = true;
    this.error = '';

    try {
      const account = await firstValueFrom(this.authService.identity());
      
      if (!account) {
        throw new Error('User not logged in');
      }

      const newName = (this.form.value.displayName || '').trim();
      if (newName) {
        localStorage.setItem('user_display_name', newName);
      }

      this.trackWeightChange();

      const { displayName, allergies, foodDislikes, ...profileFields } = this.form.value;
      const newAllergies = (allergies ?? []).join(',');
      const newDislikes = (foodDislikes ?? '').trim();
      const restrictionsChanged =
        parseAllergies(this.fullProfile.allergies).join(',') !== parseAllergies(newAllergies).join(',') ||
        (this.fullProfile.foodDislikes ?? '').trim().toLowerCase() !== newDislikes.toLowerCase() ||
        (this.fullProfile.cookingEffort ?? 'SIMPLE') !== (profileFields.cookingEffort ?? 'SIMPLE');

      const payload = {
        ...this.fullProfile,
        ...profileFields,
        allergies: newAllergies,
        foodDislikes: newDislikes,
        user: { 
          id: account.id, 
          login: account.login 
        },
        updatedAt: new Date().toISOString()
      };

      console.log('Submitting Profile:', payload);

      await firstValueFrom(this.userProfileService.saveProfile(payload));

      // The current meal plan was built for the old food preferences: drop it so a new one is generated
      if (restrictionsChanged) {
        this.planService.clearPlan();
      }

      window.dispatchEvent(new CustomEvent('profile-updated'));

      if (this.returnFrom === 'settings') {
        await this.navCtrl.navigateBack('/tabs/tab4');
      } else if (this.returnFrom === 'missing' || this.returnFrom === 'review') {
        this.navCtrl.back();
      } else {
        await this.navCtrl.navigateRoot('/tabs/tab1');
      }

    } catch (err: any) {
      console.error('Save failed:', err);
      this.error = this.i18n.t('ps.saveFailed');
    } finally {
      this.loading = false;
    }
  }

  private trackWeightChange() {
    const newWeight = parseFloat(this.form.value.weightKg as any);
    if (!newWeight || isNaN(newWeight)) return;

    let history: { date: string; weight: number }[] = [];
    try {
      const raw = localStorage.getItem('weight_history');
      if (raw) history = JSON.parse(raw);
    } catch { }

    const today = new Date().toISOString().split('T')[0];
    const lastEntry = history.length > 0 ? history[history.length - 1] : null;

    if (!lastEntry || Math.abs(lastEntry.weight - newWeight) > 0.01) {
      history.push({ date: today, weight: newWeight });
    }

    if (history.length > 30) history = history.slice(-30);
    localStorage.setItem('weight_history', JSON.stringify(history));
  }
}