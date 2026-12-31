import { AfterViewInit, Component, ElementRef, NgZone, OnDestroy, effect, inject, input, viewChild } from '@angular/core';
import { I18n } from '../i18n/i18n.service';
import type { CharacterId } from './rig';
import { Clip, Step } from './stage';

/**
 * A scene acted out by the squad. Plays once when it comes into view and again when tapped; `loop` keeps it
 * going. With reduced motion it stands still at its fullest moment until tapped.
 */
@Component({
  selector: 'app-squad-scene',
  standalone: true,
  template: `<button type="button" (click)="play()" [attr.aria-label]="label() || i18n.t('sq.scene')"><svg #stage viewBox="0 0 390 290" aria-hidden="true"></svg></button>`,
  styles: `
    :host { display: block; }
    button { display: block; width: 100%; padding: 0; border: none; background: #fff; color: inherit; border-radius: inherit; overflow: hidden; }
    svg { display: block; width: 100%; height: auto; font-family: inherit; }
  `,
})
export class SquadSceneComponent implements AfterViewInit, OnDestroy {
  readonly steps = input.required<Step[]>();
  readonly cast = input<CharacterId[]>([]);
  readonly board = input<string | undefined>(undefined);
  readonly loop = input(false);
  /** Said by screen readers. */
  readonly label = input('');
  readonly i18n = inject(I18n);
  private readonly zone = inject(NgZone);
  private readonly stage = viewChild.required<ElementRef<SVGElement>>('stage');
  private readonly calm = matchMedia('(prefers-reduced-motion: reduce)').matches;
  private clip?: Clip;
  private key = '';
  private frame = 0;
  private started = 0;
  private seen = false;
  private visible = false;
  private observer?: IntersectionObserver;

  constructor() {
    effect(() => {
      // polling hands over an equal copy every few seconds: only a different scene starts again
      const scene = { cast: this.cast(), steps: this.steps(), board: this.board() }, key = JSON.stringify(scene);
      if (key === this.key) return;
      this.key = key;
      this.clip = new Clip(scene);
      this.seen = false;
      this.show(this.calm ? this.clip.duration * 0.6 : 0);
      if (this.visible) this.enter();
    });
  }

  ngAfterViewInit() {
    this.show(this.calm ? (this.clip?.duration ?? 0) * 0.6 : 0);
    this.observer = new IntersectionObserver(
      entries => {
        this.visible = entries[entries.length - 1].isIntersecting;
        if (this.visible) this.enter();
        else if (this.loop()) this.stop();
      },
      { threshold: 0.6 }
    );
    this.observer.observe(this.stage().nativeElement);
  }

  ngOnDestroy() {
    this.observer?.disconnect();
    this.stop();
  }

  play() {
    this.stop();
    this.started = performance.now();
    this.zone.runOutsideAngular(() => (this.frame = requestAnimationFrame(now => this.tick(now))));
  }

  private enter() {
    if (this.calm || (this.seen && !this.loop())) return;
    this.seen = true;
    this.play();
  }

  private tick(now: number) {
    if (!this.clip) return;
    const t = (now - this.started) / 1000;
    this.show(Math.min(t, this.clip.duration));
    if (t < this.clip.duration) this.frame = requestAnimationFrame(n => this.tick(n));
    else if (this.loop()) this.frame = requestAnimationFrame(() => this.play());
  }

  private stop() {
    cancelAnimationFrame(this.frame);
  }

  private show(t: number) {
    // Our own drawing; the only words in it that come from outside are escaped where they are drawn (props.ts)
    if (this.clip) this.stage().nativeElement.innerHTML = this.clip.render(t);
  }
}
