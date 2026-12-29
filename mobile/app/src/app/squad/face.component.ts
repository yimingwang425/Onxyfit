import { Component, computed, inject, input } from '@angular/core';
import { DomSanitizer } from '@angular/platform-browser';
import { CharacterId, Face, portrait } from './rig';

/** A partner's face, for lists and chat bubbles. */
@Component({
  selector: 'app-squad-face',
  standalone: true,
  template: `<span [innerHTML]="art()" aria-hidden="true"></span>`,
  styles: `
    :host { display: inline-block; flex: none; width: 40px; height: 40px; border-radius: 50%; overflow: hidden; background: var(--bg); box-shadow: inset 0 0 0 0.5px var(--line); }
    span, span ::ng-deep svg { display: block; width: 100%; height: 100%; }
  `,
})
export class SquadFaceComponent {
  readonly who = input.required<CharacterId>();
  readonly face = input<Face>('calm');
  private readonly clean = inject(DomSanitizer);
  // drawn by our own code from two enums
  protected readonly art = computed(() => this.clean.bypassSecurityTrustHtml(portrait(this.who(), this.face())));
}
