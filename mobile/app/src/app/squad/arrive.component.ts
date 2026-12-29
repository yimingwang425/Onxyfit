import { Component, computed, inject, signal } from '@angular/core';
import { I18n, TPipe } from '../i18n/i18n.service';
import { SquadService } from '../services/squad.service';

/** "I'm here": one tap at the gym, once a day. Only for who has a squad. Afterwards it says when, and promises nothing. */
@Component({
  selector: 'app-squad-arrive',
  standalone: true,
  imports: [TPipe],
  template: `
    @if (badge()?.squad) {
      @if (at(); as time) {
        <span role="status">{{ 'sq.arrivedAt' | t: { time } }}</span>
      } @else {
        <button type="button" [disabled]="busy()" (click)="$event.stopPropagation(); tap()">{{ (failed() ? 'train.retry' : 'sq.arrive') | t }}</button>
      }
    }
  `,
  styles: `
    :host { display: contents; }
    button, span { display: inline-flex; align-items: center; min-height: 36px; font-size: var(--fs-subhead); font-weight: 600; white-space: nowrap; }
    button { padding: 0 16px; border: 1px solid currentColor; border-radius: 999px; background: none; color: inherit; }
    button:disabled { opacity: 0.4; }
    span { font-weight: 400; font-size: var(--fs-footnote); opacity: 0.72; }
  `,
})
export class SquadArriveComponent {
  private readonly api = inject(SquadService);
  private readonly i18n = inject(I18n);
  readonly badge = this.api.badge;
  readonly busy = signal(false);
  readonly failed = signal(false);
  readonly at = computed(() => {
    const at = this.badge()?.arrivedAt;
    return at ? this.i18n.date(new Date(at), { hour: '2-digit', minute: '2-digit', hour12: false }) : '';
  });

  tap() {
    this.busy.set(true);
    this.api.arrived().subscribe({
      next: () => {
        this.busy.set(false);
        navigator.vibrate?.(12);
      },
      error: () => {
        this.busy.set(false);
        this.failed.set(true);
      },
    });
  }
}
