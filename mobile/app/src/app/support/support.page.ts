import { Component, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { IonBackButton, IonButtons, IonContent, IonFooter, IonHeader, IonTitle, IonToolbar } from '@ionic/angular/standalone';
import { I18n, TPipe } from '../i18n/i18n.service';
import { POLL_MS, SupportMessage, SupportService, lastId } from '../services/support.service';
import { ComposerComponent, SupportThreadComponent } from './chat.component';

/** Help: the common questions, and a conversation with a person. */
@Component({
  selector: 'app-support',
  standalone: true,
  imports: [CommonModule, TPipe, SupportThreadComponent, ComposerComponent, IonHeader, IonToolbar, IonTitle, IonButtons, IonBackButton, IonContent, IonFooter],
  template: `
    <ion-header class="ion-no-border">
      <ion-toolbar>
        <ion-buttons slot="start"><ion-back-button defaultHref="/tabs/tab4" color="dark" text=""></ion-back-button></ion-buttons>
        <ion-title>{{ 'support.title' | t }}</ion-title>
      </ion-toolbar>
    </ion-header>
    <ion-content>
      <div class="page">
        <section>
          <h2>{{ 'support.faq' | t }}</h2>
          <details *ngFor="let q of questions">
            <summary>{{ 'faq.' + q | t }}</summary>
            <p>{{ 'faq.' + q + '.a' | t }}</p>
          </details>
        </section>
        <section>
          <h2>{{ 'support.chat' | t }}</h2>
          <p class="lead">{{ 'support.lead' | t }}</p>
          <app-support-thread [messages]="messages"></app-support-thread>
          <p class="state" *ngIf="closed" role="status">{{ 'support.closed' | t }}</p>
          <p class="state" *ngIf="error" role="alert">{{ error }}</p>
        </section>
      </div>
    </ion-content>
    <ion-footer class="ion-no-border">
      <app-composer [busy]="sending" [placeholder]="'support.placeholder' | t" (sent)="send($event)"></app-composer>
    </ion-footer>
  `,
  styles: `
    .page { display: flex; flex-direction: column; gap: 26px; padding: 8px 16px 20px; }
    h2 { margin: 0 0 6px; font-size: var(--fs-headline); font-weight: 700; }
    details { border-bottom: 0.5px solid var(--line); }
    summary { display: flex; justify-content: space-between; align-items: center; gap: 12px; padding: 13px 0; font-size: var(--fs-subhead); font-weight: 600; cursor: pointer; list-style: none; }
    summary::-webkit-details-marker { display: none; }
    summary::after { content: ''; flex: none; width: 8px; height: 8px; margin-right: 4px; border: solid var(--ink-3); border-width: 0 2px 2px 0; transform: rotate(45deg); transition: transform 0.2s; }
    details[open] summary::after { transform: rotate(-135deg); }
    details p { margin: -4px 0 14px; font-size: var(--fs-subhead); line-height: 1.5; color: var(--ink-2); }
    .lead { margin: 0 0 10px; font-size: var(--fs-footnote); line-height: 1.45; color: var(--ink-2); }
    .state { margin: 14px 0 0; text-align: center; font-size: var(--fs-footnote); color: var(--ink-2); }
  `,
})
export class SupportPage {
  readonly questions = ['meals', 'change', 'form', 'data', 'pro', 'credits'];
  messages: SupportMessage[] = [];
  closed = false;
  sending = false;
  error = '';
  @ViewChild(ComposerComponent) composer?: ComposerComponent;
  private timer?: ReturnType<typeof setInterval>;

  constructor(private support: SupportService, private i18n: I18n) {}

  ionViewWillEnter() {
    this.refresh(true);
    clearInterval(this.timer);
    this.timer = setInterval(() => {
      if (!document.hidden) this.refresh();
    }, POLL_MS);
  }

  ionViewWillLeave() {
    clearInterval(this.timer);
  }

  private refresh(first = false) {
    this.support.read().subscribe({
      next: c => {
        // an answer that left before a message was sent would take it off the screen again
        if (this.sending || lastId(c.messages) < lastId(this.messages)) return;
        this.messages = c.messages;
        this.closed = c.closed;
        this.error = '';
      },
      error: () => {
        if (first) this.error = this.i18n.t('support.loadFailed');
      },
    });
  }

  send(text: string) {
    this.sending = true;
    this.error = '';
    this.support.write(text).subscribe({
      next: c => {
        this.sending = false;
        this.messages = c.messages;
        this.closed = false;
        if (this.composer) this.composer.text = '';
      },
      error: e => {
        this.sending = false;
        this.error = this.i18n.t(e.status === 429 ? 'support.limit' : 'support.sendFailed');
      },
    });
  }
}
