import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';
import { TPipe } from '../i18n/i18n.service';

/** What goes to the AI model provider, what never does, and who that is. Keep it true to what the server sends. */
@Component({
  selector: 'app-ai-consent',
  standalone: true,
  imports: [CommonModule, TPipe],
  template: `
    <dl>
      <div *ngFor="let k of ['sent', 'never', 'who', 'without']">
        <dt>{{ 'ai.' + k | t }}</dt>
        <dd>{{ 'ai.' + k + '.d' | t }}</dd>
      </div>
    </dl>
  `,
  styles: `
    dl { margin: 0; }
    div { padding: 11px 0; border-bottom: 0.5px solid var(--line); }
    div:last-child { border: none; }
    dt { font-size: var(--fs-subhead); font-weight: 600; }
    dd { margin: 2px 0 0; font-size: var(--fs-footnote); line-height: 1.45; color: var(--ink-2); }
  `,
})
export class AiConsentComponent {}
