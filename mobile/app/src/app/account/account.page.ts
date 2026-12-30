import { Component, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink } from '@angular/router';
import { IonContent } from '@ionic/angular/standalone';
import { I18n, TPipe } from '../i18n/i18n.service';
import { AuthService } from '../services/auth';
import { DataExportService } from '../services/data-export.service';
import { isAdmin } from '../services/admin.service';
import { tryWholeApp } from '../guards/web';

/** What is left of the app on the web: take your data, delete your account, and the console for administrators. */
@Component({
  selector: 'app-account',
  standalone: true,
  imports: [CommonModule, TPipe, RouterLink, IonContent],
  template: `
    <ion-content>
      <main>
        <a class="logo" href="/"><img src="assets/img/onyxfit-logo.svg" alt="OnyxFit" /></a>
        <h1>{{ 'acc.title' | t }}</h1>
        <ng-container *ngIf="auth.isLoggedIn(); else signedOut">
          <p *ngIf="email()">{{ email() }}</p>
          <p>{{ 'acc.phone' | t }}</p>
          <nav>
            <a *ngIf="admin()" [routerLink]="['/admin']">{{ 'admin.title' | t }}</a>
            <button type="button" (click)="download()" [disabled]="busy()">{{ 'acc.export' | t }}</button>
            <a [routerLink]="['/auth/delete-account']">{{ 'settings.delete' | t }}</a>
            <button type="button" (click)="signOut()">{{ 'settings.logout' | t }}</button>
          </nav>
          <p *ngIf="failed()" role="alert">{{ 'acc.failed' | t }}</p>
        </ng-container>
        <ng-template #signedOut>
          <p>{{ 'acc.signIn' | t }}</p>
          <nav><a [routerLink]="['/auth/login-email']">{{ 'acc.toSignIn' | t }}</a></nav>
        </ng-template>
      </main>
    </ion-content>
  `,
  styles: `
    main { max-width: 480px; margin: 0 auto; padding: 32px 20px; }
    .logo img { width: 104px; }
    h1 { margin: 40px 0 8px; font-size: var(--fs-title1); font-weight: 700; }
    p { margin: 4px 0; font-size: var(--fs-body); color: var(--ink-2); }
    nav { display: grid; margin-top: 24px; border-top: 1px solid var(--line); }
    nav > * { padding: 16px 0; border: 0; border-bottom: 1px solid var(--line); background: none; color: var(--ink); font: inherit; font-size: var(--fs-headline); font-weight: 600; text-align: left; text-decoration: none; }
  `,
})
export class AccountPage {
  readonly auth = inject(AuthService);
  readonly i18n = inject(I18n);
  private readonly files = inject(DataExportService);
  readonly email = signal('');
  readonly admin = signal(false);
  readonly busy = signal(false);
  readonly failed = signal(false);

  ionViewWillEnter() {
    if (!this.auth.isLoggedIn()) return;
    this.auth.identity(true).subscribe({
      next: a => { this.email.set(a?.email ?? ''); this.admin.set(isAdmin(a)); },
      // the sign-in has run out
      error: e => { if (e?.status === 401) this.auth.logout(); },
    });
  }

  async download() {
    this.busy.set(true);
    this.failed.set(false);
    try { await this.files.save(await this.files.fetch()); } catch { this.failed.set(true); }
    this.busy.set(false);
  }

  signOut() {
    tryWholeApp(false);
    this.auth.logout();
  }
}
