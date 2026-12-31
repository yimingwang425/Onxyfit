import { Component, input, model } from '@angular/core';
import { RouterLink } from '@angular/router';
import { IonRouterLink } from '@ionic/angular/standalone';
import { TPipe } from '../i18n/i18n.service';
import { ConsentCheckComponent } from '../legal/consent-check.component';

/**
 * What the user agrees to about their data, in two sentences and one box to tick; everything else is on the page
 * the link opens. Keep it, and assets/legal/data.*.md, true to what the server sends.
 *   all  the terms, the privacy policy and the use of their data
 *   new  the use of their data, by somebody who agreed to the terms when signing up
 *   ai   their data going to the AI model, where that alone is asked
 */
@Component({
  selector: 'app-data-consent',
  standalone: true,
  imports: [TPipe, RouterLink, IonRouterLink, ConsentCheckComponent],
  template: `
    <p>{{ (scope() === 'ai' ? 'dc.ai' : 'dc.lead') | t }} <a [routerLink]="['/data']">{{ 'dc.more' | t }}</a></p>
    @if (ask()) {
      <app-consent-check [(checked)]="agreed">
        @if (scope() === 'all') {
          {{ 'dc.read' | t }} <a [routerLink]="['/terms']">{{ 'legal.terms' | t }}</a>{{ 'dc.sep' | t }}<a [routerLink]="['/privacy']">{{ 'legal.privacy' | t }}</a>{{ 'dc.and' | t }}<a [routerLink]="['/data']">{{ 'legal.data' | t }}</a>{{ 'dc.end' | t }}
        } @else {
          {{ (scope() === 'ai' ? 'dc.agreeAi' : 'dc.agree') | t }}
        }
      </app-consent-check>
    }
  `,
  styles: `
    p { margin: 0 0 12px; font-size: var(--fs-subhead); line-height: 1.5; color: var(--ink-2); }
    a { color: var(--ink); text-decoration: underline; text-underline-offset: 2px; }
    p a { white-space: nowrap; }
  `,
})
export class DataConsentComponent {
  readonly scope = input<'all' | 'new' | 'ai'>('ai');
  readonly ask = input(true);
  readonly agreed = model(false);
}
