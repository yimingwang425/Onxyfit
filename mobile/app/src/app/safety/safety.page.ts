import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, Router } from '@angular/router';
import { NavController } from '@ionic/angular';
import { IonBackButton, IonButtons, IonContent, IonHeader, IonTitle, IonToggle, IonToolbar } from '@ionic/angular/standalone';
import { firstValueFrom } from 'rxjs';
import { I18n, TPipe } from '../i18n/i18n.service';
import { PlanService } from '../services/plan.service';
import { HealthFlag, SafetyService, needsCare } from '../services/safety.service';
import { AiConsentComponent } from './ai-consent.component';
import { HealthNoticeComponent } from './health-notice.component';

/**
 * Health and privacy: the health notice, and the switch for AI processing. Shown by itself the first
 * time to someone who has not read the notice, and whenever something needs the AI while it is off.
 */
@Component({
  selector: 'app-safety',
  standalone: true,
  templateUrl: 'safety.page.html',
  styleUrls: ['safety.page.scss'],
  imports: [CommonModule, TPipe, HealthNoticeComponent, AiConsentComponent, IonHeader, IonToolbar, IonTitle, IonContent, IonButtons, IonBackButton, IonToggle],
})
export class SafetyPage {
  flags = new Set<HealthFlag>();
  /** The stored answer to the notice; which conditions apply is not stored, so it can't be shown again. */
  care = false;
  noticeRead = true;
  aiOn = false;
  /** Opened because something needed the AI. */
  asked = false;
  editing = false;
  saving = false;
  error = '';

  constructor(
    private safety: SafetyService,
    private plans: PlanService,
    private route: ActivatedRoute,
    private router: Router,
    private nav: NavController,
    private i18n: I18n
  ) {}

  ionViewWillEnter() {
    this.asked = this.route.snapshot.queryParamMap.has('ai');
    this.safety.load().subscribe({
      next: s => {
        this.noticeRead = !!s?.noticeAt;
        this.care = !!s?.care;
        this.aiOn = !!s?.aiConsentAt;
        this.editing = !this.noticeRead;
      },
      error: () => (this.error = this.i18n.t('common.notSavedMessage')),
    });
  }

  /** The answer to the notice. A changed answer changes what the plan may do, so the plan is rebuilt. */
  async saveNotice() {
    const care = needsCare(this.flags);
    const changed = care !== this.care;
    await this.save({ care }, changed);
    if (!this.error) {
      this.noticeRead = true;
      this.care = care;
      this.editing = false;
    }
  }

  async setAi(on: boolean) {
    if (on === this.aiOn) return;
    this.aiOn = on;
    const first = this.plans.getCurrentPlan()?.mealStatus === 'consent';
    await this.save({ aiConsent: on }, false);
    if (this.error) {
      this.aiOn = !on;
      return;
    }
    // the plan was made without meals: they can be made now
    if (on && first) this.plans.regenerateMeals().subscribe({ error: () => undefined });
    if (on && this.asked) this.nav.back();
  }

  private async save(change: { care?: boolean; aiConsent?: boolean }, rebuild: boolean) {
    this.saving = true;
    this.error = '';
    try {
      await firstValueFrom(this.safety.update(change));
      if (rebuild && this.plans.getCurrentPlan()) await firstValueFrom(this.plans.generatePlan());
    } catch {
      this.error = this.i18n.t('common.notSavedMessage');
    } finally {
      this.saving = false;
    }
  }

  done() {
    this.router.navigateByUrl('/tabs/tab1', { replaceUrl: true });
  }
}
