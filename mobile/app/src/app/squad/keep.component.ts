import { Component, computed, inject, input } from '@angular/core';
import { DomSanitizer } from '@angular/platform-browser';
import { TPipe } from '../i18n/i18n.service';

/** What each of them keeps adding to: a handbook, a scoreboard, a shelf of awards, a jar of stones, a report. */
const ICONS: Record<string, string> = {
  milo: '<path d="M10 7h26a4 4 0 0 1 4 4v30H14a4 4 0 0 1-4-4z"/><path d="M10 37a4 4 0 0 1 4-4h26M18 15h14M18 22h9"/>',
  rhea: '<rect x="6" y="11" width="36" height="26" rx="4"/><path d="M24 11v26M13 19l3-2v13M31 17h6v6h-6v7h6"/>',
  juno: '<path d="M15 7h18v11a9 9 0 0 1-18 0zM15 10H8a7 7 0 0 0 8 10M33 10h7a7 7 0 0 1-8 10M24 27v8M16 41h16M19 41c0-4 2-6 5-6s5 2 5 6"/>',
  kai: '<path d="M14 7h20v5a7 7 0 0 1 3 6v18a5 5 0 0 1-5 5H16a5 5 0 0 1-5-5V18a7 7 0 0 1 3-6zM14 12h20"/><ellipse cx="18" cy="36" rx="4" ry="2.6"/><ellipse cx="28" cy="36" rx="4.6" ry="3"/><ellipse cx="22" cy="30" rx="4.2" ry="2.8"/>',
  noa: '<rect x="8" y="8" width="32" height="32" rx="4"/><path d="M8 18h32M8 29h32M20 18v22M13 13h8"/>',
};

@Component({
  selector: 'app-keep-icon',
  standalone: true,
  template: `<span [innerHTML]="art()" aria-hidden="true"></span>`,
  styles: `
    :host { display: block; flex: none; }
    span, span ::ng-deep svg { display: block; width: 100%; height: 100%; }
    span ::ng-deep svg { fill: none; stroke: currentColor; stroke-width: 2.2; stroke-linecap: round; stroke-linejoin: round; }
  `,
})
export class KeepIconComponent {
  readonly who = input.required<string>();
  private readonly clean = inject(DomSanitizer);
  // only ever one of the drawings above
  protected readonly art = computed(() => this.clean.bypassSecurityTrustHtml(`<svg viewBox="0 0 48 48">${Object.hasOwn(ICONS, this.who()) ? ICONS[this.who()] : ''}</svg>`));
}

/** One thing a partner added, stamped with what the user said of it. */
@Component({
  selector: 'app-keep-card',
  standalone: true,
  imports: [TPipe, KeepIconComponent],
  template: `
    <header><app-keep-icon [who]="who()"></app-keep-icon>{{ 'sq.' + who() + '.keep' | t }}</header>
    <p>{{ text() }}</p>
    @if (chosen()) {
      <b [class.no]="chosen() !== yes()">{{ chosen() }}</b>
    }
  `,
  styles: `
    :host { display: block; position: relative; min-width: 200px; padding: 11px 14px 14px; border: 1.5px solid var(--ink); border-radius: 16px; background: var(--bg); color: var(--ink); }
    header { display: flex; align-items: center; gap: 7px; font-size: var(--fs-caption); font-weight: 600; color: var(--ink-2); }
    app-keep-icon { width: 20px; height: 20px; }
    p { margin: 7px 0 0; font-size: var(--fs-headline); font-weight: 600; line-height: 1.42; overflow-wrap: anywhere; }
    b { display: block; width: fit-content; margin: 9px 0 0 auto; padding: 2px 10px; border: 2px solid var(--ink); border-radius: 7px; font-size: var(--fs-footnote); transform: rotate(-5deg); animation: stamp 0.28s ease-out; }
    .no { border-style: dashed; color: var(--ink-2); border-color: var(--ink-2); }
    @keyframes stamp { from { transform: rotate(-5deg) scale(1.7); opacity: 0; } }
    @media (prefers-reduced-motion: reduce) { b { animation: none; } }
  `,
})
export class KeepCardComponent {
  readonly who = input.required<string>();
  readonly text = input.required<string>();
  readonly chosen = input<string | null | undefined>();
  /** The answer that lets it stand. */
  readonly yes = input<string | undefined>();
}
