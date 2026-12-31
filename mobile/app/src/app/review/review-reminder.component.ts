import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { TPipe } from '../i18n/i18n.service';
import { REMINDER_HOURS, ReminderChannel, ReviewReminderService } from '../services/review-reminder.service';
import { onPhone } from './phone-reminder';

/** The switch for the Sunday reminder, on the review itself and in the settings. */
@Component({
  selector: 'app-review-reminder',
  standalone: true,
  imports: [CommonModule, TPipe],
  template: `
    <div class="card" *ngIf="reminders.state() as r">
      <div class="row">
        <span class="text">
          <strong id="rem-label">{{ 'rem.title' | t }}</strong>
          <small>{{ (r.channel === 'phone' ? 'rem.byPhone' : r.channel === 'email' ? 'rem.byEmail' : phone ? 'rem.offPhone' : 'rem.offEmail') | t: { email: r.email } }}</small>
        </span>
        <button type="button" class="switch" role="switch" aria-labelledby="rem-label" [attr.aria-checked]="!!r.channel" [class.on]="r.channel" [disabled]="busy" (click)="toggle()"><i></i></button>
      </div>
      <label class="row time" *ngIf="r.channel">
        <span>{{ 'rem.when' | t }}</span>
        <select [disabled]="busy" (change)="move($any($event.target).value)">
          <option *ngFor="let h of hours" [value]="h" [selected]="h === r.hour">{{ h }}:00</option>
        </select>
      </label>
      <button type="button" class="link" *ngIf="phone && r.channel === 'email'" [disabled]="busy" (click)="use('phone')">{{ 'rem.usePhone' | t }}</button>
      <p class="problem" role="alert" *ngIf="problem">
        {{ problem | t }}
        <button type="button" class="link" *ngIf="problem === 'rem.denied'" (click)="use('email')">{{ 'rem.useEmail' | t }}</button>
      </p>
    </div>
  `,
  styles: `
    .card { padding: var(--rem-pad, 12px 14px); border: var(--rem-border, none); border-radius: var(--rem-radius, var(--radius-m)); background: var(--rem-bg, var(--fill)); }
    .row { display: flex; align-items: center; gap: 12px; }
    .text { flex: 1; min-width: 0; display: flex; flex-direction: column; }
    strong { font-size: var(--fs-subhead); font-weight: 600; line-height: 1.3; }
    small { margin-top: 1px; font-size: var(--fs-footnote); line-height: 1.35; color: var(--ink-2); overflow-wrap: anywhere; }
    .switch { position: relative; flex-shrink: 0; width: 46px; height: 28px; padding: 0; border: none; border-radius: 999px; background: #8a8a8a; transition: background 0.15s; }
    .switch i { position: absolute; top: 3px; left: 3px; width: 22px; height: 22px; border-radius: 50%; background: #fff; transition: transform 0.15s; }
    .switch.on { background: var(--ink); }
    .switch.on i { transform: translateX(18px); }
    .switch:disabled { opacity: 0.5; }
    .time { justify-content: space-between; margin-top: 10px; padding-top: 10px; border-top: 0.5px solid var(--line); font-size: var(--fs-subhead); }
    select { height: 34px; padding: 0 10px; border: none; border-radius: var(--radius-s); background: var(--rem-field, var(--bg)); color: var(--ink); font: inherit; font-weight: 600; }
    .link { padding: 6px 0 0; border: none; background: none; color: var(--ink); font-size: var(--fs-footnote); font-weight: 600; text-decoration: underline; }
    .problem { margin: 8px 0 0; font-size: var(--fs-footnote); line-height: 1.4; font-weight: 600; }
  `,
})
export class ReviewReminderComponent implements OnInit {
  readonly phone = onPhone();
  readonly hours = REMINDER_HOURS;
  busy = false;
  problem = '';

  constructor(readonly reminders: ReviewReminderService) {}

  ngOnInit() {
    // without it there is just no switch: nothing here is worth an error on the page around it
    this.reminders.load().catch(() => undefined);
  }

  toggle() {
    if (this.reminders.state()?.channel) this.run(() => this.reminders.turnOff().then(() => true));
    else this.use(this.phone ? 'phone' : 'email');
  }

  use(channel: ReminderChannel) {
    this.run(() => this.reminders.turnOn(channel));
  }

  move(hour: string) {
    const channel = this.reminders.state()?.channel;
    if (channel) this.run(() => this.reminders.turnOn(channel, Number(hour)));
  }

  private async run(change: () => Promise<boolean>) {
    if (this.busy) return;
    this.busy = true;
    this.problem = '';
    try {
      if (!(await change())) this.problem = 'rem.denied';
    } catch {
      this.problem = 'common.notSavedMessage';
    } finally {
      this.busy = false;
    }
  }
}
