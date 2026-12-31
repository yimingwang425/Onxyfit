import { Component, ViewEncapsulation, effect, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute } from '@angular/router';
import { HttpClient } from '@angular/common/http';
import { IonBackButton, IonButtons, IonContent, IonHeader, IonTitle, IonToolbar } from '@ionic/angular/standalone';
import { firstValueFrom } from 'rxjs';
import { I18n, TPipe } from '../i18n/i18n.service';
import { AuthService } from '../services/auth';
import { LEGAL_VERSIONS, LegalDoc, fillLegal, isDraft, toHtml } from './legal';

/** The privacy policy, the terms of use, or how data is used in plain words, by route. Open to anyone, signed in or not: the stores link to them. */
@Component({
  selector: 'app-legal',
  standalone: true,
  imports: [CommonModule, TPipe, IonHeader, IonToolbar, IonTitle, IonContent, IonButtons, IonBackButton],
  // the policy's own elements come from its text, so scoped styles would not reach them
  encapsulation: ViewEncapsulation.None,
  template: `
    <ion-header class="ion-no-border">
      <ion-toolbar>
        <ion-buttons slot="start"><ion-back-button [defaultHref]="home" color="dark" text=""></ion-back-button></ion-buttons>
        <ion-title>{{ 'legal.' + doc | t }}</ion-title>
        <button slot="end" type="button" class="policy-lang" (click)="toggle()">{{ lang() === 'zh' ? 'English' : '中文' }}</button>
      </ion-toolbar>
    </ion-header>
    <ion-content>
      <p class="policy-note" *ngIf="draft()" role="note">{{ 'legal.draft' | t }}</p>
      <p class="policy-note" *ngIf="failed()" role="alert">{{ 'legal.failed' | t }}</p>
      <article class="policy" [lang]="lang()" [innerHTML]="html()"></article>
    </ion-content>
  `,
  styles: `
    .policy-lang { margin-right: 16px; border: none; background: none; color: var(--ink); font-size: var(--fs-footnote); font-weight: 600; }
    .policy-note { margin: 8px 16px 0; padding: 10px 12px; border-radius: var(--radius-s); background: var(--fill); font-size: var(--fs-footnote); font-weight: 600; }
    .policy { max-width: 720px; margin: 0 auto; padding: 4px 16px calc(var(--ion-safe-area-bottom) + 32px); font-size: var(--fs-subhead); line-height: 1.55; color: var(--ink); overflow-wrap: anywhere; }
    .policy h1 { margin: 16px 0 4px; font-size: var(--fs-title1); font-weight: 700; }
    .policy h2 { margin: 28px 0 8px; font-size: var(--fs-headline); font-weight: 700; }
    .policy p { margin: 8px 0; }
    .policy ul { margin: 8px 0; padding-left: 20px; }
    .policy li { margin: 4px 0; }
    .policy a { color: inherit; text-decoration: underline; }
    .policy .table { margin: 10px 0; overflow-x: auto; }
    .policy table { min-width: 100%; border-collapse: collapse; font-size: var(--fs-footnote); line-height: 1.45; }
    .policy th, .policy td { min-width: 84px; padding: 8px 10px 8px 0; border-bottom: 0.5px solid var(--line); text-align: left; vertical-align: top; overflow-wrap: normal; }
    .policy th { font-weight: 600; color: var(--ink-2); }
  `,
})
export class LegalPage {
  readonly doc: LegalDoc;
  readonly draft = signal(false);
  readonly lang = signal<'en' | 'zh'>('en');
  readonly html = signal('');
  readonly failed = signal(false);
  readonly home: string;

  constructor(private http: HttpClient, route: ActivatedRoute, i18n: I18n, auth: AuthService) {
    this.doc = route.snapshot.data['doc'] ?? 'privacy';
    this.home = auth.isLoggedIn() ? '/tabs/tab4' : '/auth/welcome';
    this.lang.set(i18n.lang());
    effect(() => void this.load(this.lang()));
  }

  toggle() {
    this.lang.set(this.lang() === 'zh' ? 'en' : 'zh');
  }

  private async load(lang: 'en' | 'zh') {
    try {
      const md = await firstValueFrom(this.http.get(`assets/legal/${this.doc}.${lang}.md`, { responseType: 'text' }));
      if (lang !== this.lang()) return;
      this.draft.set(isDraft(md, LEGAL_VERSIONS[this.doc]));
      this.html.set(toHtml(fillLegal(md, lang, LEGAL_VERSIONS[this.doc])));
      this.failed.set(false);
    } catch {
      this.failed.set(true);
    }
  }
}
