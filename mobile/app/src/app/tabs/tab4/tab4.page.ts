import { Component, OnInit, OnDestroy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { IonicModule } from '@ionic/angular';
import { Router } from '@angular/router';
import { AuthService } from '../../services/auth';
import { UserProfileService } from '../../services/user-profile'; 
import { addIcons } from 'ionicons';
import { settingsOutline, chevronForward, personOutline, statsChartOutline, chatbubbleEllipsesOutline, bookmarkOutline, sparklesOutline, linkOutline, helpBuoyOutline, gridOutline } from 'ionicons/icons';
import { BillingService, daysLeft } from '../../services/billing.service';

import { SupportService } from '../../services/support.service';
import { isAdmin } from '../../services/admin.service';
import { I18n, TPipe } from '../../i18n/i18n.service';

@Component({
  selector: 'app-tab4',
  standalone: true,
  imports: [CommonModule, IonicModule, TPipe],
  templateUrl: './tab4.page.html',
  styleUrls: ['./tab4.page.scss'],
})
export class Tab4Page implements OnInit, OnDestroy {
  avatar = '🐶';
  displayName = 'User';
  email = '';
  profile: any = {};
  aiPlanInfo: any = {};
  admin = false;

  private animalEmojis = ['🐶','🐱','🐭','🐹','🐰','🦊','🐻','🐼','🐨','🐯','🦁','🐷','🐵'];

  constructor(
    private auth: AuthService, 
    private router: Router,
    private userProfileService: UserProfileService,
    readonly billing: BillingService,
    readonly support: SupportService,
    private i18n: I18n
  ) {
    addIcons({ settingsOutline, chevronForward, personOutline, statsChartOutline, chatbubbleEllipsesOutline, bookmarkOutline, sparklesOutline, linkOutline, helpBuoyOutline, gridOutline });
  }

  private profileUpdatedHandler = (ev: any) => {
    this.loadProfile();
  };

  ngOnInit(): void {
    this.pickAvatar();
    this.loadProfile();
    window.addEventListener('profile-updated', this.profileUpdatedHandler as EventListener);
  }

  ngOnDestroy(): void {
    window.removeEventListener('profile-updated', this.profileUpdatedHandler as EventListener);
  }
  
  ionViewWillEnter() {
    this.pickAvatar();
    this.loadProfile();
    this.loadAIPlanInfo();
    this.billing.refresh().subscribe({ error: () => undefined });
    this.support.refreshUnread().subscribe({ error: () => undefined });
    this.auth.identity().subscribe({ next: a => (this.admin = isAdmin(a)), error: () => undefined });
  }

  /** Where the plan stands, at a glance: beta, trial days, active, or an upgrade prompt. */
  get proStatus(): string {
    const s = this.billing.status();
    if (!s) return '';
    if (!s.enforced) return this.i18n.t('pro.row.beta');
    if (s.status === 'TRIAL') return this.i18n.t('pro.row.trial', { n: daysLeft(s.trialEndsAt) });
    return this.i18n.t(s.pro ? 'pro.row.active' : 'pro.row.free');
  }

  goToSupport() {
    this.router.navigate(['/support']);
  }

  goToAdmin() {
    this.router.navigate(['/admin']);
  }

  goToConnect() {
    this.router.navigate(['/connect']);
  }

  goToPro() {
    this.router.navigate(['/pro']);
  }

  private loadAIPlanInfo() {
    try {
      const planStr = localStorage.getItem('current_ai_plan');
      if (planStr) {
        const plan = JSON.parse(planStr);
        this.aiPlanInfo = {
          workoutType: plan.workoutType || '',
          calories: plan.caloriesKcal || '',
          protein: plan.proteinG || '',
        };
      }
    } catch { }
  }

  private pickAvatar() {
    const email = localStorage.getItem('registered_email') || '';
    if (email) {
      const key = `user_avatar_${email}`;
      const saved = localStorage.getItem(key);
      if (saved) {
        this.avatar = saved;
        return;
      }
      const idx = this.emailHashIndex(email, this.animalEmojis.length);
      this.avatar = this.animalEmojis[idx];
      try { localStorage.setItem(key, this.avatar); } catch (e) {}
      return;
    }

    const savedGlobal = localStorage.getItem('user_avatar');
    if (savedGlobal) {
      this.avatar = savedGlobal;
      return;
    }

    const idx = Math.floor(Math.random() * this.animalEmojis.length);
    this.avatar = this.animalEmojis[idx];
    try { localStorage.setItem('user_avatar', this.avatar); } catch (e) {}
  }

  private loadProfile() {
    const regEmail = localStorage.getItem('registered_email') || '';
    this.email = regEmail;
    const savedName = localStorage.getItem('user_display_name');
    this.displayName = savedName || (regEmail ? regEmail.split('@')[0] : 'User');
    this.userProfileService.getProfileData().subscribe({
      next: (data: any) => {
        if (Array.isArray(data) && data.length > 0) {
          this.profile = data[0];
        } else {
          this.profile = {};
        }
      },
      error: (err: any) => {
        console.error('Tab4: Failed to load profile', err);
      }
    });
  }

  private emailHashIndex(email: string, modulo: number): number {
    let h = 0;
    for (let i = 0; i < email.length; i++) {
      h = (h * 31 + email.charCodeAt(i)) >>> 0;
    }
    return h % modulo;
  }

  goToCoach() {
    this.router.navigateByUrl('/coach');
  }

  goToCoachNotes() {
    this.router.navigateByUrl('/coach/notes');
  }

  goToProgress() {
    this.router.navigateByUrl('/progress');
  }

  goToSettings() {
    this.router.navigateByUrl('/auth/settings');
  }

  goToEditProfile() {
    this.router.navigateByUrl('/auth/settings'); 
  }

  logout() {
    try { this.auth.logout(); } catch (e) {}
    this.router.navigateByUrl('/auth/welcome', { replaceUrl: true });
  }
}