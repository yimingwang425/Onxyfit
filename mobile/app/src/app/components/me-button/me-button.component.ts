import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { TPipe } from '../../i18n/i18n.service';
import { SupportService } from '../../services/support.service';

/** The way to one's own page, at the top right of every tab. */
@Component({
  selector: 'app-me-button',
  standalone: true,
  imports: [RouterLink, TPipe],
  template: `
    <a [routerLink]="['/tabs/tab4']" [attr.aria-label]="'home.profile' | t">
      <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="8.5" r="3.6" /><path d="M4.8 19.5c1-3.6 3.8-5.4 7.2-5.4s6.2 1.8 7.2 5.4" /></svg>
      @if (support.unread()) {
        <i></i>
      }
    </a>
  `,
  styles: `
    a { position: relative; flex: none; display: grid; place-items: center; width: 36px; height: 36px; border-radius: 50%; background: var(--fill); color: var(--ink); }
    svg { width: 21px; fill: none; stroke: currentColor; stroke-width: 1.8; stroke-linecap: round; }
    i { position: absolute; top: 1px; right: 1px; width: 9px; height: 9px; border-radius: 50%; background: #c0362c; box-shadow: 0 0 0 2px var(--bg); }
  `,
})
export class MeButtonComponent {
  readonly support = inject(SupportService);
}
