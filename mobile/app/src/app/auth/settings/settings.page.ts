import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterModule, Router } from '@angular/router';
import {
  IonHeader,
  IonToolbar,
  IonTitle,
  IonContent,
  IonList,
  IonItem,
  IonLabel,
  IonToggle,
  IonButton,
  IonButtons,
  IonBackButton,
  IonIcon
} from '@ionic/angular/standalone';
import { addIcons } from 'ionicons';
import { chevronForward } from 'ionicons/icons';
import { AuthService } from '../../services/auth';
import { PasswordResetService } from '../../services/password-reset';
import { AlertController } from '@ionic/angular';
import { ALLERGY_DISCLAIMER, HEALTH_DISCLAIMER } from '../../services/dietary';
import { I18n, LangSetting, TPipe } from '../../i18n/i18n.service';

@Component({
  selector: 'app-settings',
  standalone: true,
  imports: [
    CommonModule, 
    RouterModule,
    IonHeader,
    IonToolbar,
    IonTitle,
    IonContent,
    IonList,
    IonItem,
    IonLabel,
    IonToggle,
    IonButton,
    IonButtons,
    IonBackButton,
    IonIcon,
    TPipe
  ],
  templateUrl: './settings.page.html',
  styleUrls: ['./settings.page.scss']
})
export class SettingsPage {
  
  constructor(
    private router: Router,
    private auth: AuthService,
    private passwordResetService: PasswordResetService,
    private alertCtrl: AlertController,
    private i18n: I18n
  ) {
    addIcons({ chevronForward });
  }

  languageLabel(): string {
    const labels: Record<LangSetting, string> = { system: 'settings.langSystem', en: 'settings.langEn', zh: 'settings.langZh' };
    return this.i18n.t(labels[this.i18n.setting()]);
  }

  /** The app follows the phone's language unless the user picks one here. */
  async chooseLanguage() {
    const current = this.i18n.setting();
    const option = (value: LangSetting, key: string) => ({ type: 'radio' as const, label: this.i18n.t(key), value, checked: current === value });
    const alert = await this.alertCtrl.create({
      header: this.i18n.t('settings.language'),
      inputs: [option('system', 'settings.langSystem'), option('en', 'settings.langEn'), option('zh', 'settings.langZh')],
      buttons: [
        { text: this.i18n.t('common.cancel'), role: 'cancel' },
        { text: this.i18n.t('common.ok'), handler: (value: LangSetting) => this.i18n.set(value) },
      ],
    });
    await alert.present();
  }

  async showHealthDisclaimer() {
    const alert = await this.alertCtrl.create({
      header: 'Health disclaimer',
      message: `${HEALTH_DISCLAIMER}\n\n${ALLERGY_DISCLAIMER}`,
      buttons: ['OK']
    });
    await alert.present();
  }

  goToNotifications() {
    this.router.navigate(['/auth/notification']).catch(()=>{});
  }

  changeEmail() {
    this.router.navigate(['/auth/change-email']).catch(()=>{});
  }

  changePassword() {
  const email = localStorage.getItem('registered_email');
  if (!email) {
    this.router.navigate(['/auth/password-reset-email']);
    return;
  }

  this.passwordResetService.sendOtp(email).subscribe({
    next: () => {
      this.router.navigate(['/auth/password-reset-verify']);
    },
    error: () => {
      this.router.navigate(['/auth/password-reset-email']);
    }
  });
}

  editPersonalInfo() {
    this.router.navigate(['/auth/user-profile-setup'], { queryParams: { from: 'settings' } }).catch(()=>{});
  }

  deleteAccount() {
    this.router.navigate(['/auth/delete-account']).catch(()=>{});
  }

  logout() {
    this.auth.logout();
    
    this.router.navigateByUrl('/auth/welcome', { replaceUrl: true });
  }
}