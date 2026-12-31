import { Component, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { CommonModule } from '@angular/common';
import { IonContent } from '@ionic/angular/standalone';
import { TPipe } from '../i18n/i18n.service';
import { ReviewReminderService } from '../services/review-reminder.service';

/**
 * Where the email's "turn off" link leads, signed in or not. It takes a tap, because mail scanners open
 * every link they see.
 */
@Component({
  selector: 'app-reminder-off',
  standalone: true,
  imports: [CommonModule, RouterLink, TPipe, IonContent],
  template: `
    <ion-content>
      <div class="page">
        <h1>{{ (state() === 'done' ? 'rem.offDone' : 'rem.offTitle') | t }}</h1>
        <p>{{ (state() === 'done' ? 'rem.offDoneNote' : 'rem.offNote') | t }}</p>
        <p role="alert" *ngIf="state() === 'failed'"><b>{{ 'common.notSavedMessage' | t }}</b></p>
        <button type="button" *ngIf="state() !== 'done'; else home" [disabled]="state() === 'busy'" (click)="off()">{{ 'rem.offButton' | t }}</button>
        <ng-template #home><a [routerLink]="['/tabs/tab1']">{{ 'rem.openApp' | t }}</a></ng-template>
      </div>
    </ion-content>
  `,
  styles: `
    .page { max-width: 480px; margin: 0 auto; padding: calc(var(--ion-safe-area-top) + 56px) 16px 24px; }
    h1 { margin: 0 0 6px; font-size: var(--fs-title1); font-weight: 700; letter-spacing: -0.02em; }
    p { margin: 0 0 20px; font-size: var(--fs-subhead); line-height: 1.45; color: var(--ink-2); }
    button { width: 100%; height: 48px; border: none; border-radius: var(--radius-m); background: var(--ink); color: var(--bg); font-size: var(--fs-body); font-weight: 600; }
    button:disabled { opacity: 0.5; }
    a { color: var(--ink); font-size: var(--fs-subhead); font-weight: 600; text-decoration: underline; }
  `,
})
export class ReminderOffPage {
  readonly state = signal<'ask' | 'busy' | 'done' | 'failed'>('ask');

  constructor(private route: ActivatedRoute, private reminders: ReviewReminderService) {}

  off() {
    this.state.set('busy');
    this.reminders.turnOffByToken(this.route.snapshot.paramMap.get('token') ?? '').subscribe({
      next: () => this.state.set('done'),
      error: () => this.state.set('failed'),
    });
  }
}
