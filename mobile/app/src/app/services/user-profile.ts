import { Injectable, inject } from '@angular/core';
import { I18n } from '../i18n/i18n.service';
import { HttpClient, HttpHeaders } from '@angular/common/http';
import { Observable, of } from 'rxjs';
import { delay, tap } from 'rxjs/operators';
import { environment } from '../../environments/environment';

export type UserProfileDto = {
  id?: number;
  age: number;
  heightCm: number;
  weightKg: number;
  activityLevel: 'SEDENTARY' | 'LIGHT' | 'MODERATE' | 'ACTIVE' | 'VERY_ACTIVE';
  goal: 'LOSE' | 'MAINTAIN' | 'GAIN';
  dietPref: 'BALANCED' | 'HIGH_PROTEIN' | 'VEGETARIAN' | 'NO_PREFERENCE';
  metabolicProfile?: 'PROFILE_1' | 'PROFILE_2'; 
  cookingEffort?: 'MINIMAL' | 'SIMPLE' | 'ENTHUSIAST';
  /** Comma-separated allergen codes, e.g. 'PEANUT,DAIRY' */
  allergies?: string;
  /** Comma-separated foods to keep out of the meal plan */
  foodDislikes?: string;
  /** The app's language, for what the server writes: en or zh. */
  locale?: string;
  /** The privacy policy version agreed to; needed to create a profile, never sent back. */
  healthConsent?: string;
  createdAt?: string;
  user?: any;
};

@Injectable({
  providedIn: 'root'
})
export class UserProfileService {
  private useMock = false;
  
  private readonly endpoint = `${environment.apiUrl}/user-profiles`;

  private requiredFields: (keyof UserProfileDto)[] = [
    'age', 'heightCm', 'weightKg', 'activityLevel', 'goal', 'dietPref'
  ];

  /** Each required field's label key. */
  private fieldLabels: Record<string, string> = {
    age: 'ob.age',
    heightCm: 'ob.height',
    weightKg: 'ob.weight',
    activityLevel: 'pf.activity',
    goal: 'pf.goal',
    dietPref: 'pf.diet',
  };

  private readonly i18n = inject(I18n);

  constructor(private http: HttpClient) {}

  useRealBackend() {
    this.useMock = false;
  }

  saveProfile(profile: UserProfileDto): Observable<any> {
    if (this.useMock) {
      return of({ success: true, data: profile }).pipe(
        delay(600),
        tap(() => {
           const current = this.getProfile() || {};
           const updated = { ...current, ...profile };
           console.log('Profile Saved to LocalStorage:', updated);
           localStorage.setItem('user_profile', JSON.stringify(updated));
        })
      );
    } else {
      const token = localStorage.getItem('authenticationToken');
      let headers = new HttpHeaders();
      if (token) {
        headers = headers.set('Authorization', `Bearer ${token}`);
      }

      if (profile.id) {
        console.log('Updating Profile (PUT), ID:', profile.id);
        return this.http.put<any>(`${this.endpoint}/${profile.id}`, profile, { headers });
      } else {
        console.log('Creating new Profile (POST)');
        return this.http.post<any>(this.endpoint, profile, { headers });
      }
    }
  }

  getProfileData(): Observable<any> {
      const token = localStorage.getItem('authenticationToken');
      let headers = new HttpHeaders();
      if (token) {
        headers = headers.set('Authorization', `Bearer ${token}`);
      }
      return this.http.get<any>(this.endpoint, { headers });
  }

  /**
   * Saves the app's language on the profile when it differs, so what the server writes (weekly
   * report, coach cards, reasons) is in the language the app shows. Best effort: offline or
   * signed out, it tries again next time.
   */
  syncLocale(lang: 'en' | 'zh' = this.i18n.lang()) {
    const token = localStorage.getItem('authenticationToken');
    if (!token) return;
    const headers = new HttpHeaders().set('Authorization', `Bearer ${token}`);
    this.http.get<UserProfileDto | UserProfileDto[]>(this.endpoint, { headers }).subscribe({
      next: found => {
        const profile = Array.isArray(found) ? found[0] : found;
        if (!profile?.id || profile.locale === lang) return;
        this.http
          .patch(`${this.endpoint}/${profile.id}`, { id: profile.id, locale: lang }, { headers: headers.set('Content-Type', 'application/merge-patch+json') })
          .subscribe({ error: () => {} });
      },
      error: () => {},
    });
  }

  getProfile(): UserProfileDto | null {
    const p = localStorage.getItem('user_profile');
    return p ? JSON.parse(p) : null;
  }

  getMissingFields(profile?: any): string[] {
    const target = profile || this.getProfile();
    
    if (!target) {
      return Object.values(this.fieldLabels).map(k => this.i18n.t(k));
    }

    const missing: string[] = [];
    this.requiredFields.forEach(key => {
      const val = target[key];
      if (val === null || val === undefined || val === '') {
        missing.push(this.i18n.t(this.fieldLabels[key as string]));
      }
    });
    
    return missing;
  }

  /** The profile as "Label: value" lines, in the app's language. */
  getSummaryString(profile?: any): string {
    const target = profile || this.getProfile();
    if (!target) return this.i18n.t('pf.none');
    const t = (k: string) => this.i18n.t(k);
    const allergies = (target.allergies ? String(target.allergies).split(',') : [])
      .map((a: string) => a.trim())
      .filter((a: string) => a)
      .map((a: string) => t('allergen.' + a))
      .join(this.i18n.lang() === 'zh' ? '、' : ', ');
    const sep = this.i18n.lang() === 'zh' ? '：' : ': ';
    return [
      [t('ob.age'), target.age || '-'],
      [t('ob.height'), target.heightCm ? `${target.heightCm} cm` : '-'],
      [t('ob.weight'), target.weightKg ? `${target.weightKg} kg` : '-'],
      [t('pf.activity'), target.activityLevel ? t('ob.act.' + target.activityLevel) : '-'],
      [t('pf.goal'), target.goal ? t('ob.goal.' + target.goal) : '-'],
      [t('pf.diet'), target.dietPref ? t('diet.' + target.dietPref) : '-'],
      [t('pf.allergies'), allergies || t('pf.noneShort')],
      [t('pf.avoid'), target.foodDislikes || '-'],
    ]
      .map(([label, value]) => label + sep + value)
      .join('\n');
  }

}