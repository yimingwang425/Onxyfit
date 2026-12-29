import { Component, computed, inject, input } from '@angular/core';
import { TPipe, I18n } from '../i18n/i18n.service';

interface Line { name: string; tel?: string; url?: string }

/** Where to turn, by where the phone is: fixed, checked by hand, and never written by a model. */
export function helpLines(zone: string, region: string): { talk: Line[]; urgent: string } {
  if (/^Asia\/(Shanghai|Urumqi|Chongqing|Harbin)$/.test(zone)) return { talk: [{ name: 'sq.help.cn', tel: '12356' }], urgent: '120' };
  if (zone === 'Asia/Singapore') return { talk: [{ name: 'sq.help.sg', tel: '1767' }], urgent: '995' };
  if (/^(America|Pacific)\//.test(zone) && (region === 'US' || region === 'CA')) return { talk: [{ name: 'sq.help.us', tel: '988' }], urgent: '911' };
  if (zone === 'Europe/London') return { talk: [{ name: 'sq.help.uk', tel: '116123' }], urgent: '999' };
  return { talk: [{ name: 'sq.help.world', url: 'https://findahelpline.com' }], urgent: '' };
}

/** What answers instead of the partners when a message may mean the user is in danger. */
@Component({
  selector: 'app-squad-help',
  standalone: true,
  imports: [TPipe],
  template: `
    <div role="status">
      <strong>{{ 'sq.help.' + kind() + '.title' | t }}</strong>
      <p>{{ 'sq.help.' + kind() + '.text' | t }}</p>
      @if (kind() !== 'urgent') {
        @for (l of lines.talk; track l.name) {
          <a [href]="l.tel ? 'tel:' + l.tel : l.url" [target]="l.url ? '_blank' : '_self'" rel="noopener"><span>{{ l.name | t }}</span><b>{{ l.tel || 'findahelpline.com' }}</b></a>
        }
      }
      @if (lines.urgent) {
        <a [href]="'tel:' + lines.urgent"><span>{{ 'sq.help.emergency' | t }}</span><b>{{ lines.urgent }}</b></a>
      } @else {
        <p>{{ 'sq.help.emergencyAny' | t }}</p>
      }
      <small>{{ 'sq.help.note' | t }}</small>
    </div>
  `,
  styles: `
    div { padding: 16px; border-radius: 18px; background: var(--bg); border: 1.5px solid var(--ink); }
    strong { font-size: var(--fs-headline); }
    p { margin: 6px 0 10px; font-size: var(--fs-subhead); line-height: 1.5; }
    a { display: flex; justify-content: space-between; align-items: center; gap: 12px; min-height: 46px; padding: 0 14px; margin-top: 8px; border-radius: 12px; background: var(--ink); color: var(--bg); text-decoration: none; font-size: var(--fs-subhead); }
    b { white-space: nowrap; }
    small { display: block; margin-top: 12px; font-size: var(--fs-footnote); line-height: 1.45; color: var(--ink-2); }
  `,
})
export class SquadHelpComponent {
  readonly danger = input<string>('self_harm');
  readonly kind = computed(() => (['eating', 'urgent'].includes(this.danger()) ? this.danger() : 'self_harm'));
  readonly lines = helpLines(Intl.DateTimeFormat().resolvedOptions().timeZone, (navigator.language.split('-')[1] ?? '').toUpperCase());
  readonly i18n = inject(I18n);
}
