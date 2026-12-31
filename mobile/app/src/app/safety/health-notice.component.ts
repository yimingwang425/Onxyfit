import { Component, EventEmitter, Input, Output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { TPipe } from '../i18n/i18n.service';
import { HEALTH_FLAGS, HealthFlag } from '../services/safety.service';

/** Who should ask a doctor before using the app, as a question with a tap for each. */
@Component({
  selector: 'app-health-notice',
  standalone: true,
  imports: [CommonModule, TPipe],
  template: `
    <div class="flags" [class.compact]="compact">
      <button type="button" *ngFor="let f of flags" role="checkbox" [attr.aria-checked]="value.has(f)" [class.on]="value.has(f)" (click)="toggle(f)">
        <span class="box"></span>
        <span><strong>{{ 'hn.' + f | t }}</strong><small *ngIf="!compact">{{ 'hn.' + f + '.d' | t }}</small></span>
      </button>
    </div>
    <p class="doctor" *ngIf="value.size" role="status">{{ 'hn.doctor' | t }}</p>
    <p class="small" *ngIf="!compact">{{ 'hn.private' | t }}</p>
  `,
  styles: `
    .flags { display: flex; flex-direction: column; gap: 8px; }
    button { display: flex; align-items: center; gap: 12px; padding: 12px 14px; border: 1.5px solid transparent; border-radius: var(--radius-m); background: var(--fill); color: var(--ink); text-align: left; }
    .compact { flex-direction: row; flex-wrap: wrap; }
    .compact button { padding: 10px 14px; border-radius: 999px; }
    .compact .box { display: none; }
    .compact .on { background: var(--ink); color: var(--bg); }
    button.on { border-color: var(--ink); background: var(--bg); }
    .box { flex: none; width: 22px; height: 22px; border-radius: 7px; border: 1.5px solid var(--ink-3); background: var(--bg); }
    .on .box { border-color: var(--ink); background: var(--ink) url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24'%3E%3Cpath d='M6 12.5l4 4 8-9' fill='none' stroke='white' stroke-width='3' stroke-linecap='round' stroke-linejoin='round'/%3E%3C/svg%3E") center/18px no-repeat; }
    strong { display: block; font-size: var(--fs-subhead); font-weight: 600; }
    small { font-size: var(--fs-footnote); color: var(--ink-2); line-height: 1.35; }
    .doctor { margin: 12px 0 0; padding: 12px 14px; border: 1.5px solid var(--ink); border-radius: var(--radius-m); font-size: var(--fs-footnote); font-weight: 600; line-height: 1.45; }
    .small { margin: 12px 0 0; font-size: var(--fs-caption); line-height: 1.45; color: var(--ink-2); }
  `,
})
export class HealthNoticeComponent {
  readonly flags = HEALTH_FLAGS;
  /** Only the names, as chips. */
  @Input() compact = false;
  @Input() value = new Set<HealthFlag>();
  @Output() readonly valueChange = new EventEmitter<Set<HealthFlag>>();

  toggle(flag: HealthFlag) {
    const next = new Set(this.value);
    if (!next.delete(flag)) next.add(flag);
    this.value = next;
    this.valueChange.emit(next);
  }
}
