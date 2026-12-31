import { Component, inject } from '@angular/core';
import { I18n, TPipe } from '../../i18n/i18n.service';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import {
  IonHeader,
  IonToolbar,
  IonTitle,
  IonContent,
  IonButtons,
  IonBackButton,
  IonButton,
  IonItem,
  IonInput,
  AlertController, IonList, IonLabel, IonIcon, IonRouterLink } from '@ionic/angular/standalone';
import { Router, RouterLink } from '@angular/router';
import { BillingService } from '../../services/billing.service';
import { AuthService } from '../../services/auth';
import { HttpClient } from '@angular/common/http';
import { environment } from '../../../environments/environment';

@Component({
  selector: 'app-delete-account',
  standalone: true,
  imports: [TPipe, IonIcon, IonLabel, IonList, 
    CommonModule,
    FormsModule,
    IonHeader,
    IonToolbar,
    IonTitle,
    IonContent,
    IonButtons,
    IonBackButton,
    IonButton,
    IonItem,
    IonInput,
    IonRouterLink,
    RouterLink
  ],
  templateUrl: './delete-account.page.html',
  styleUrls: ['./delete-account.page.scss']
})
export class DeleteAccountPage {
  readonly i18n = inject(I18n);

  confirmText = '';
  isDeleting = false;

  private API_URL = environment.apiUrl;

  constructor(
    private router: Router,
    private auth: AuthService,
    private alertCtrl: AlertController,
    private http: HttpClient,
    private billing: BillingService
  ) {}

  /** Paying in a store, which only the user can stop: deleting the account here does not. */
  get subscribed(): boolean {
    const s = this.billing.status();
    return (s?.status === 'ACTIVE' || s?.status === 'GRACE') && s.willRenew !== false;
  }

  get canDelete(): boolean {
    return this.confirmText === 'DELETE';
  }

  async onDelete() {
    if (!this.canDelete || this.isDeleting) return;

    const alert = await this.alertCtrl.create({
      header: this.i18n.t('del.sure'),
      message: this.i18n.t('del.sureMsg'),
      buttons: [
        { text: this.i18n.t('common.cancel'), role: 'cancel' },
        {
          text: this.i18n.t('del.delete'),
          role: 'destructive',
          handler: () => this.executeDelete()
        }
      ]
    });
    await alert.present();
  }

  private async executeDelete() {
    this.isDeleting = true;

    try {
      await this.http.delete(`${this.API_URL}/account`).toPromise();
      this.clearAllLocalData();
      this.auth.logout();
    } catch (err) {
      this.isDeleting = false;
      const errorAlert = await this.alertCtrl.create({
        header: this.i18n.t('del.error'),
        message: this.i18n.t('del.failed'),
        buttons: ['OK']
      });
      await errorAlert.present();
    }
  }

  private clearAllLocalData() {
    const email = localStorage.getItem('registered_email') || '';
    if (email) {
      localStorage.removeItem(`user_avatar_${email}`);
    }
    const keys = [
      'user_profile', 'registered_email', 'user_avatar',
      'has_confirmed_plan_start', '_mock_change_email',
      'today_mood', 'today_water', 'last_log_date',
      'pref_notifications', 'temp_register_email',
      'temp_register_password'
    ];
    keys.forEach(k => localStorage.removeItem(k));
  }
}