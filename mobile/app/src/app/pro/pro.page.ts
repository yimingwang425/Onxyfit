import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { IonBackButton, IonButtons, IonContent, IonHeader, IonIcon, IonRouterLink, IonSpinner, IonToolbar, ToastController } from '@ionic/angular/standalone';
import { addIcons } from 'ionicons';
import { barbellOutline, chatbubblesOutline, checkmark, constructOutline, notificationsOutline, pulseOutline, receiptOutline } from 'ionicons/icons';
import { I18n, TPipe } from '../i18n/i18n.service';
import { BillingService, PRO_FEATURES, PlanId, Price, ProFeature, daysLeft, priceRegion, prices } from '../services/billing.service';

const ICONS: Record<ProFeature, string> = {
  progression: 'barbell-outline',
  repair: 'construct-outline',
  insight: 'pulse-outline',
  follow_up: 'notifications-outline',
  coach: 'chatbubbles-outline',
  order: 'receipt-outline',
};

/**
 * What Pro adds, the plan and the way to buy it. Opened from Me, or by the server turning down a
 * Pro feature, in which case that feature leads.
 */
@Component({
  selector: 'app-pro',
  templateUrl: 'pro.page.html',
  styleUrls: ['pro.page.scss'],
  standalone: true,
  imports: [CommonModule, IonHeader, IonToolbar, IonButtons, IonBackButton, IonContent, IonIcon, IonSpinner, IonRouterLink, RouterLink, TPipe],
})
export class ProPage {
  readonly icons = ICONS;
  readonly prices: Price[] = prices(
    priceRegion(Intl.DateTimeFormat().resolvedOptions().timeZone, navigator.languages?.length ? navigator.languages : [navigator.language])
  );
  feature: ProFeature | null = null;
  features: ProFeature[] = PRO_FEATURES;
  plan: PlanId = 'annual';
  loading = true;
  restoring = false;

  constructor(
    readonly billing: BillingService,
    private route: ActivatedRoute,
    private i18n: I18n,
    private toast: ToastController
  ) {
    addIcons({ barbellOutline, constructOutline, pulseOutline, notificationsOutline, chatbubblesOutline, checkmark, receiptOutline });
  }

  ionViewWillEnter() {
    const f = this.route.snapshot.queryParamMap.get('feature') as ProFeature | null;
    this.feature = f && PRO_FEATURES.includes(f) ? f : null;
    // the feature that brought the user here first
    this.features = this.feature ? [this.feature, ...PRO_FEATURES.filter(x => x !== this.feature)] : PRO_FEATURES;
    this.loading = !this.billing.status();
    this.billing.refresh().subscribe({ next: () => (this.loading = false), error: () => (this.loading = false) });
  }

  /** One line on where the account stands. */
  get standing(): string {
    const s = this.billing.status();
    if (!s) return '';
    if (!s.enforced) return this.i18n.t('pro.openBeta');
    const date = (iso: string | null) => (iso ? this.i18n.date(new Date(iso), { year: 'numeric', month: 'short', day: 'numeric' }) : '');
    switch (s.status) {
      case 'TRIAL':
        return this.i18n.t('pro.trialLeft', { n: daysLeft(s.trialEndsAt) });
      case 'ACTIVE':
        return this.i18n.t(s.willRenew === false ? 'pro.activeEnds' : 'pro.activeRenews', { date: date(s.periodEndsAt) });
      case 'GRACE':
        return this.i18n.t('pro.grace');
      default:
        return this.i18n.t(s.trialEndsAt && !s.product ? 'pro.trialOver' : 'pro.expired');
    }
  }

  /** Buying is offered unless the account already pays (a trial can buy early). */
  get canBuy(): boolean {
    const s = this.billing.status();
    return !!s && s.enforced && s.status !== 'ACTIVE' && s.status !== 'GRACE';
  }

  buy() {
    const link = this.billing.purchaseLink(this.plan);
    if (!link) {
      this.say('pro.notYet');
      return;
    }
    window.open(link, '_blank', 'noopener');
  }

  /** After paying elsewhere (the web checkout, another device): ask the server again. */
  restore() {
    this.restoring = true;
    this.billing.refresh().subscribe({
      next: s => {
        this.restoring = false;
        this.say(s.status === 'ACTIVE' || s.status === 'GRACE' ? 'pro.restored' : 'pro.nothingToRestore');
      },
      error: () => {
        this.restoring = false;
        this.say('pro.restoreFailed');
      },
    });
  }

  manage() {
    const link = this.billing.manageLink();
    if (link) window.open(link, '_blank', 'noopener');
    else this.say('pro.manageByEmail');
  }

  private async say(key: string) {
    const t = await this.toast.create({ message: this.i18n.t(key), duration: 2600, position: 'bottom' });
    await t.present();
  }
}
