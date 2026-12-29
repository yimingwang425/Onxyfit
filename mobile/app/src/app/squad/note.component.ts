import { Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TPipe } from '../i18n/i18n.service';
import { SquadService } from '../services/squad.service';
import { SquadFaceComponent } from './face.component';

/** What a partner wrote after the user checked in, on today's page until it is read. Nothing when nobody did. */
@Component({
  selector: 'app-squad-note',
  standalone: true,
  imports: [RouterLink, TPipe, SquadFaceComponent],
  template: `
    @if (note(); as n) {
      <a [routerLink]="['/squad', n.thread]" role="status">
        <app-squad-face [who]="$any(n.message.who)"></app-squad-face>
        <span>
          <strong>{{ 'sq.' + n.message.who | t }}<small>{{ (n.thread === 'group' ? 'sq.inGroup' : 'sq.toYou') | t }}</small></strong>
          <q>{{ n.message.text || ('sq.didSomething' | t) }}</q>
        </span>
      </a>
    }
  `,
  styles: `
    a { display: flex; align-items: center; gap: 12px; margin-top: 10px; padding: 12px 14px; border-radius: var(--radius-l); background: var(--fill); color: var(--ink); text-decoration: none; animation: in 0.35s ease-out; }
    app-squad-face { width: 44px; height: 44px; }
    span { flex: 1; min-width: 0; }
    strong { display: block; font-size: var(--fs-subhead); }
    small { margin-left: 6px; font-size: var(--fs-caption); font-weight: 400; color: var(--ink-2); }
    q { display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 2; overflow: hidden; margin-top: 2px; font-size: var(--fs-subhead); line-height: 1.4; quotes: none; }
    @keyframes in { from { opacity: 0; transform: translateY(8px); } }
    @media (prefers-reduced-motion: reduce) { a { animation: none; } }
  `,
})
export class SquadNoteComponent {
  readonly note = computed(() => this.api.badge()?.note ?? null);
  private readonly api = inject(SquadService);
}
