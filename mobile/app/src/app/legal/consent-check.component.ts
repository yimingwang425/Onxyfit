import { Component, model } from '@angular/core';

/** A box the user ticks to agree. It always starts empty: consent has to be something they do. */
@Component({
  selector: 'app-consent-check',
  standalone: true,
  template: `
    <label>
      <input type="checkbox" [checked]="checked()" (change)="checked.set($any($event.target).checked)" />
      <span><ng-content></ng-content></span>
    </label>
  `,
  styles: `
    :host { display: block; }
    label { display: flex; align-items: flex-start; gap: 10px; padding: 12px 14px; border-radius: var(--radius-m); background: var(--fill); font-size: var(--fs-footnote); line-height: 1.45; color: var(--ink); cursor: pointer; }
    input { flex-shrink: 0; width: 20px; height: 20px; margin: 0; accent-color: var(--ink); }
  `,
})
export class ConsentCheckComponent {
  readonly checked = model(false);
}
