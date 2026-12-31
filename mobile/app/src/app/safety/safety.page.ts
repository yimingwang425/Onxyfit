import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { NavController } from '@ionic/angular';
import { IonBackButton, IonButtons, IonContent, IonHeader, IonRouterLink, IonTitle, IonToolbar } from '@ionic/angular/standalone';
import { Capacitor } from '@capacitor/core';
import { firstValueFrom } from 'rxjs';
import { I18n, TPipe } from '../i18n/i18n.service';
import { ConsentCheckComponent } from '../legal/consent-check.component';
import { PRIVACY_VERSION, TERMS_VERSION } from '../legal/legal';
import { DataExportService } from '../services/data-export.service';
import { PlanService } from '../services/plan.service';
import { HealthFlag, SafetyService, needsCare } from '../services/safety.service';
import { AiConsentComponent } from './ai-consent.component';
import { HealthNoticeComponent } from './health-notice.component';

/**
 * Health and privacy: the consent to us using health data, the health notice, the consent to AI
 * processing, and the user's copy of their data. Shown by itself to someone who has not read the notice
 * or not agreed to the current terms or privacy policy, and whenever something needs the AI while it is off.
 */
@Component({
  selector: 'app-safety',
  standalone: true,
  templateUrl: 'safety.page.html',
  styleUrls: ['safety.page.scss'],
  imports: [CommonModule, TPipe, HealthNoticeComponent, AiConsentComponent, IonHeader, IonToolbar, IonTitle, IonContent, IonButtons, IonBackButton, ConsentCheckComponent, IonRouterLink, RouterLink],
})
export class SafetyPage {
  flags = new Set<HealthFlag>();
  /** The stored answer to the notice; which conditions apply is not stored, so it can't be shown again. */
  care = false;
  noticeRead = true;
  /** Agreed to the current privacy policy. */
  healthOk = true;
  /** Agreed to the current terms of use. */
  termsOk = true;
  healthAgreed = false;
  termsAgreed = false;
  /** The app sent them here before letting them in. */
  entry = false;
  aiOn = false;
  aiSince: Date | null = null;
  aiAgreed = false;
  /** The exported data, ready to be saved. */
  file: File | null = null;
  exporting = false;
  exportFailed = false;
  /** Opened because something needed the AI. */
  asked = false;
  editing = false;
  saving = false;
  error = '';

  constructor(
    private safety: SafetyService,
    private plans: PlanService,
    private exports: DataExportService,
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
        // no profile yet means nothing to agree to: onboarding asks
        this.healthOk = !s || s.privacyVersion === PRIVACY_VERSION;
        this.termsOk = !s || s.termsVersion === TERMS_VERSION;
        this.entry = !this.cleared;
        this.aiOn = !!s?.aiConsentAt;
        this.aiSince = s?.aiConsentAt ? new Date(s.aiConsentAt) : null;
        this.editing = !this.noticeRead;
      },
      error: () => (this.error = this.i18n.t('common.notSavedMessage')),
    });
  }

  get cleared(): boolean {
    return this.noticeRead && this.healthOk && this.termsOk;
  }

  /** Every box that is shown has been ticked. */
  get canAgree(): boolean {
    return (this.healthOk || this.healthAgreed) && (this.termsOk || this.termsAgreed);
  }

  async agree() {
    if (!this.canAgree) return;
    await this.save({ ...(this.healthOk ? {} : { healthConsent: PRIVACY_VERSION }), ...(this.termsOk ? {} : { terms: TERMS_VERSION }) }, false);
    if (!this.error) this.healthOk = this.termsOk = true;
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
    if (on === this.aiOn || (on && !this.aiAgreed)) return;
    this.aiOn = on;
    const first = this.plans.getCurrentPlan()?.mealStatus === 'consent';
    await this.save({ aiConsent: on }, false);
    if (this.error) {
      this.aiOn = !on;
      return;
    }
    this.aiSince = on ? new Date() : null;
    this.aiAgreed = false;
    // the plan was made without meals: they can be made now
    if (on && first) this.plans.regenerateMeals().subscribe({ error: () => undefined });
    if (on && this.asked) this.nav.back();
  }

  private async save(change: { care?: boolean; aiConsent?: boolean; healthConsent?: string; terms?: string }, rebuild: boolean) {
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

  /** The first tap fetches the data. In the phone app a second one saves it (see DataExportService.save). */
  async exportData() {
    this.exportFailed = false;
    this.exporting = true;
    try {
      if (this.file) {
        await this.exports.save(this.file);
        this.file = null;
      } else {
        const file = await this.exports.fetch();
        if (Capacitor.isNativePlatform()) this.file = file;
        else await this.exports.save(file);
      }
    } catch (e) {
      // closing the share sheet is not a failure
      this.exportFailed = (e as Error)?.name !== 'AbortError';
    } finally {
      this.exporting = false;
    }
  }

  done() {
    this.router.navigateByUrl('/tabs/tab1', { replaceUrl: true });
  }
}
