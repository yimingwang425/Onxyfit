import { Component, effect } from '@angular/core';
import { CommonModule } from '@angular/common';
import { IonApp, IonRouterOutlet, Platform } from '@ionic/angular/standalone';
import { Router } from '@angular/router';
import { AuthService } from './services/auth';
import { I18n } from './i18n/i18n.service';
import { UserProfileService } from './services/user-profile';
import { BillingService, ProGate } from './services/billing.service';
import { AiConsentGate } from './services/safety.service';

/** Pages our emails link to: opened as asked. Anything else starts from Today, as an app does. */
const LINKED = ['/support', '/admin'];

export function startPage(path: string, loggedIn: boolean): string {
  if (path === '/privacy' || path === '/terms') return path;
  if (!loggedIn) return '/auth/welcome';
  return LINKED.includes(path) ? path : '/tabs/tab1';
}

@Component({
  selector: 'app-root',
  templateUrl: 'app.component.html',
  styleUrls: ['app.component.scss'],
  standalone: true,
  imports: [IonApp, IonRouterOutlet, CommonModule],
})
export class AppComponent {

  showSplash = true;
  splashExit = false;

  constructor(
    private platform: Platform,
    private router: Router,
    private auth: AuthService,
    i18n: I18n,
    profiles: UserProfileService,
    billing: BillingService,
    gate: ProGate,
    consent: AiConsentGate
  ) {
    // earlier versions left the password chosen at sign-up here
    localStorage.removeItem('temp_register_password');
    this.initializeApp();
    // the plan decides which upgrade prompts show; the server enforces it either way
    if (this.auth.isLoggedIn()) billing.refresh().subscribe({ error: () => undefined });
    // a Pro feature the server turned down: show what Pro is, for that feature
    gate.required.subscribe(feature => {
      if (!this.router.url.startsWith('/pro')) this.router.navigate(['/pro'], { queryParams: { feature } });
    });
    // something needed the AI and it is off: ask, with what it means
    consent.required.subscribe(() => {
      if (!this.router.url.startsWith('/safety')) this.router.navigate(['/safety'], { queryParams: { ai: 1 } });
    });
    // what the server writes follows the app's language: on start, and whenever it changes
    effect(() => {
      const lang = i18n.lang();
      if (this.auth.isLoggedIn()) profiles.syncLocale(lang);
    });
  }

  private async initializeApp(): Promise<void> {
    await this.platform.ready();

    const target = startPage(window.location.pathname, this.auth.isLoggedIn());

    try {
      await this.router.navigateByUrl(target, { replaceUrl: true });
    } catch (err) {
      console.error('Error during app init navigation', err);
      await this.router.navigateByUrl('/auth/welcome', { replaceUrl: true });
    }

    setTimeout(() => {
      this.splashExit = true;
      setTimeout(() => {
        this.showSplash = false;
      }, 500);
    }, 1100);
  }
}