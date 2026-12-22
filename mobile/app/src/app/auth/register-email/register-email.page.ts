import { Component, inject } from '@angular/core';
import { I18n, TPipe } from '../../i18n/i18n.service';
import {
  IonHeader,
  IonToolbar,
  IonTitle,
  IonContent,
  IonItem,
  IonLabel,
  IonInput,
  IonButton,
  IonSpinner,
  IonText,
  IonBackButton,
  IonButtons,
  IonRouterLink
} from '@ionic/angular/standalone';
import { CommonModule } from '@angular/common';
import { ReactiveFormsModule, FormBuilder, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { HttpClient } from '@angular/common/http';
import { lastValueFrom } from 'rxjs';
import { ConsentCheckComponent } from '../../legal/consent-check.component';
import { RegisterService } from '../../services/register';
import { environment } from '../../../environments/environment';

@Component({
  selector: 'app-register-email',
  templateUrl: './register-email.page.html',
  standalone: true,
  imports: [TPipe, 
    IonHeader,
    IonToolbar,
    IonTitle,
    IonContent,
    IonItem,
    IonLabel,
    IonInput,
    IonButton,
    IonSpinner,
    IonText,
    IonBackButton,
    IonButtons,
    CommonModule,
    ReactiveFormsModule,
    ConsentCheckComponent,
    IonRouterLink,
    RouterLink
  ],
  styleUrls: ['../auth-shared.scss']
})
export class RegisterEmailPage {
  readonly i18n = inject(I18n);
  form = this.fb.group({
    email: ['', [
      Validators.required, 
      Validators.pattern(/^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}$/)
    ]]
  });

  /** Old enough, agrees to the terms of use and has read the privacy policy. */
  agreed = false;
  loading = false;
  error = '';

  constructor(
    private fb: FormBuilder,
    private reg: RegisterService,
    private router: Router,
    private http: HttpClient
  ) {}

  async sendOtp() {
    this.error = '';
    if (!this.agreed) return;
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      this.error = this.i18n.t('auth.emailInvalid');
      return;
    }

    const emailRaw = this.form.value.email ?? '';
    const email = (typeof emailRaw === 'string' ? emailRaw.trim() : '');

    if (!email) {
      this.error = this.i18n.t('auth.emailInvalid');
      return;
    }

    this.loading = true;

    try {
      const res: any = await lastValueFrom(
        this.http.get(`${environment.apiUrl}/check-email/${encodeURIComponent(email)}`)
      );
      if (res?.exists) {
        this.loading = false;
        this.error = this.i18n.t('auth.alreadyRegistered');
        return;
      }
    } catch (err: any) {
      // 409 = email already exists
      if (err.status === 409) {
        this.loading = false;
        this.error = this.i18n.t('auth.alreadyRegistered');
        return;
      }
    }

    try {
      const resp = await lastValueFrom(this.reg.sendOtp(email));
      this.loading = false;
      await this.router.navigateByUrl('/auth/register-verify');
    } catch (err: any) {
      console.error('sendOtp error', err);
      this.loading = false;
      this.error = (this.i18n.lang() === 'en' && (err?.error?.error ?? err?.message)) || this.i18n.t('auth.sendFailed');
    }
  }
}