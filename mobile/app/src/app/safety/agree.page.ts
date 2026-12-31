import { Component } from '@angular/core';
import { RouterLink } from '@angular/router';
import { NavController } from '@ionic/angular';
import { IonContent, IonRouterLink } from '@ionic/angular/standalone';
import { firstValueFrom } from 'rxjs';
import { I18n, TPipe } from '../i18n/i18n.service';
import { PRIVACY_VERSION, TERMS_VERSION } from '../legal/legal';
import { PlanService } from '../services/plan.service';
import { HealthFlag, Safety, SafetyService, needsCare } from '../services/safety.service';
import { DataConsentComponent } from './data-consent.component';
import { HealthNoticeComponent } from './health-notice.component';

/**
 * Stands before the app for somebody with an account who has not read the health notice, or not agreed to the
 * current terms and privacy policy (see agreedGuard): one screen, one box to tick, one tap to go on.
 */
@Component({
  selector: 'app-agree',
  standalone: true,
  imports: [TPipe, RouterLink, IonRouterLink, IonContent, DataConsentComponent, HealthNoticeComponent],
  template: `
    <ion-content [fullscreen]="true">
      <div class="page">
        <h1>{{ 'agree.title' | t }}</h1>
        @if (askHealth) {
          <section>
            <h2>{{ 'hn.title' | t }}</h2>
            <p>{{ 'agree.health' | t }}</p>
            <app-health-notice [compact]="true" [(value)]="flags"></app-health-notice>
          </section>
        }
        <section>
          <h2>{{ 'agree.data' | t }}</h2>
          <app-data-consent scope="all" [(agreed)]="agreed"></app-data-consent>
        </section>
        <footer>
          @if (error) {
            <p class="error" role="alert">{{ error }}</p>
          }
          <button type="button" class="primary" [disabled]="!agreed || saving" (click)="enter(true)">{{ (aiOn ? 'agree.enter' : 'ai.agree') | t }}</button>
          @if (!aiOn) {
            <button type="button" class="second" [disabled]="!agreed || saving" (click)="enter(false)">{{ 'ai.decline' | t }}</button>
          }
          <a class="refuse" [routerLink]="['/auth/delete-account']">{{ 'hc.refuse' | t }}</a>
        </footer>
      </div>
    </ion-content>
  `,
  styles: `
    .page { display: flex; flex-direction: column; gap: 26px; min-height: 100%; max-width: 480px; margin: 0 auto; padding: calc(var(--ion-safe-area-top) + 28px) 20px calc(var(--ion-safe-area-bottom) + 16px); }
    h1 { margin: 0; font-size: var(--fs-title1); font-weight: 700; letter-spacing: -0.01em; }
    h2 { margin: 0 0 4px; font-size: var(--fs-headline); font-weight: 700; }
    section > p { margin: 0 0 12px; font-size: var(--fs-subhead); line-height: 1.45; color: var(--ink-2); }
    footer { display: flex; flex-direction: column; margin-top: auto; }
    button { height: 52px; border: none; border-radius: var(--radius-m); font-size: var(--fs-body); font-weight: 600; }
    button:disabled { opacity: 0.4; }
    .primary { background: var(--ink); color: var(--bg); }
    .second { height: 46px; background: none; color: var(--ink); }
    .refuse { align-self: center; padding: 6px; font-size: var(--fs-caption); color: var(--ink-2); text-decoration: underline; }
    .error { margin: 0 0 10px; font-size: var(--fs-footnote); font-weight: 600; }
  `,
})
export class AgreePage {
  flags = new Set<HealthFlag>();
  /** The health notice is new to them; asked once, and changed later in the settings. */
  askHealth = true;
  aiOn = false;
  agreed = false;
  saving = false;
  error = '';
  private care = false;

  constructor(
    private safety: SafetyService,
    private plans: PlanService,
    private nav: NavController,
    private i18n: I18n
  ) {
    this.show(this.safety.state());
    // the guard has just loaded it, unless this page was opened by itself
    if (!this.safety.state()) this.safety.load().subscribe({ next: s => this.show(s), error: () => undefined });
  }

  private show(s: Safety | null) {
    this.askHealth = !s?.noticeAt;
    this.aiOn = !!s?.aiConsentAt;
    this.care = !!s?.care;
  }

  /** @param ai whether their data may go to the AI model; somebody who said yes before has nothing to choose */
  async enter(ai: boolean) {
    if (!this.agreed || this.saving) return;
    this.saving = true;
    this.error = '';
    const care = this.askHealth ? needsCare(this.flags) : this.care, first = ai && !this.aiOn;
    try {
      await firstValueFrom(
        this.safety.update({ ...(this.askHealth ? { care } : {}), healthConsent: PRIVACY_VERSION, terms: TERMS_VERSION, ...(first ? { aiConsent: true } : {}) })
      );
    } catch {
      this.error = this.i18n.t('common.notSavedMessage');
      this.saving = false;
      return;
    }
    // a changed answer changes what the plan may do; meals wait for the consent to the AI
    if (care !== this.care) this.plans.generatePlan().subscribe({ error: () => undefined });
    else if (first && this.plans.getCurrentPlan()?.mealStatus === 'consent') this.plans.regenerateMeals().subscribe({ error: () => undefined });
    await this.nav.navigateRoot('/tabs/tab1', { replaceUrl: true });
    this.saving = false;
  }
}
