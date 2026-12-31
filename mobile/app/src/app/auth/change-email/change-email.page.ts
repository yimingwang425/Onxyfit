import { Component, inject } from '@angular/core';
import { I18n, TPipe } from '../../i18n/i18n.service';
import {
  IonHeader, IonToolbar, IonTitle, IonContent, IonItem, IonLabel,
  IonInput, IonButton, IonText, IonSpinner,
  IonBackButton,
  IonButtons,
  AlertController
} from '@ionic/angular/standalone';
import { CommonModule } from '@angular/common';
import { ReactiveFormsModule, FormBuilder, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { ChangeEmailService } from '../../services/change-email';
import { AuthService } from '../../services/auth';
import { lastValueFrom } from 'rxjs';

@Component({
  selector: 'app-change-email',
  standalone: true,
  imports: [TPipe, 
    IonHeader, IonToolbar, IonTitle, IonContent, IonItem, IonLabel,
    IonInput, IonButton, IonText, IonSpinner, CommonModule, ReactiveFormsModule,
    IonBackButton,
    IonButtons
  ],
  templateUrl: './change-email.page.html',
  styleUrls: ['../auth-shared.scss']
})
export class ChangeEmailPage {
  readonly i18n = inject(I18n);
  step: 1 | 2 = 1;
  loading = false;
  error = '';

  formEmail = this.fb.group({
    newEmail: ['', [Validators.required, Validators.email]]
  });

  formOtp = this.fb.group({
    newEmail: ['', [Validators.required, Validators.email]],
    otp: ['', [Validators.required, Validators.minLength(6), Validators.maxLength(6)]]
  });

  // countdown for resend
  resendSeconds = 0;
  private resendTimer?: any;

  constructor(
    private fb: FormBuilder,
    private svc: ChangeEmailService,
    private router: Router,
    private alertCtrl: AlertController,
    private auth: AuthService
  ) {}

  async sendOtp() {
    this.error = '';
    if (this.formEmail.invalid) { this.formEmail.markAllAsTouched(); return; }
    this.loading = true;
    try {
      const newEmail = this.formEmail.value.newEmail as string;
      const res = await lastValueFrom(this.svc.sendChangeEmailOtp(newEmail));
      if (!res) {
        throw new Error('No response from server');
      }

      this.formOtp.patchValue({ newEmail });
      this.step = 2;
      this.startResendCountdown(res.expiresIn ?? 300);
    } catch (e: any) {
      this.error = (this.i18n.lang() === 'en' && (e?.error?.error ?? e?.message)) || this.i18n.t('auth.sendFailed');
    } finally { this.loading = false; }
  }

  private startResendCountdown(seconds: number) {
    this.resendSeconds = Math.max(0, Math.floor(seconds));
    if (this.resendTimer) { clearInterval(this.resendTimer); }
    this.resendTimer = setInterval(() => {
      this.resendSeconds--;
      if (this.resendSeconds <= 0) {
        clearInterval(this.resendTimer);
        this.resendTimer = undefined;
      }
    }, 1000);
  }

  async verifyOtp() {
    this.error = '';
    if (this.formOtp.invalid) { this.formOtp.markAllAsTouched(); return; }
    this.loading = true;
    try {
      const newEmail = this.formOtp.value.newEmail as string;
      const otp = this.formOtp.value.otp as string;
      const res = await lastValueFrom(this.svc.verifyChangeEmailOtp(newEmail, otp));
      if (!res || !res.verified) {
        throw new Error('Verification failed. Please check the code and try again.');
      }

      const alert = await this.alertCtrl.create({
        header: this.i18n.t('ce.changed'),
        message: this.i18n.t('ce.changedMsg', { email: newEmail }),
        backdropDismiss: false,
        buttons: [{
          text: this.i18n.t('common.ok'),
          handler: () => {
            this.auth.logout();
          }
        }]
      });
      await alert.present();

    } catch (e: any) {
      this.error = (this.i18n.lang() === 'en' && (e?.error?.error ?? e?.message)) || this.i18n.t('auth.verifyFailed');
    } finally {
      this.loading = false;
    }
  }

  resend() {
    const email = this.formOtp.value.newEmail || this.formEmail.value.newEmail;
    if (!email) { this.error = this.i18n.t('auth.noEmail'); return; }
    this.sendOtp();
  }

  cancel() {
    this.router.navigateByUrl('/auth/settings', { replaceUrl: true });
  }
}