import { AfterViewInit, Component, ElementRef, NgZone, OnDestroy, inject, output, viewChild } from '@angular/core';
import { PARTNER_IDS, PartnerId } from '../services/squad.service';
import { GREET } from './greet';
import { Clip, Step } from './stage';

const LAST = 'greeted_by';
/** Seconds of standing still between two idle moments. */
const REST = 6;
/** Where in the logo's height the letters stand, and where the tall ones end. */
const BASELINE = 0.78, CAPS = 0.02;

/** Somebody else than last time. */
export function whoGreets(random = Math.random, last = localStorage.getItem(LAST)): PartnerId {
  const others = PARTNER_IDS.filter(p => p !== last), who = others[Math.floor(random() * others.length)];
  localStorage.setItem(LAST, who);
  return who;
}

/** The logo as it is on the splash screen, so that it is the same one that moves on from there. */
const WIDTH = 220, HEIGHT = WIDTH * 532 / 1933;
const SLIDE = 0.5;
/** Once they have landed, the logo goes to where it looks best: after this long, taking this long. */
const SETTLE = 0.5, HOME = 0.8;
/** Slow, fast, slow, from 0 to 1. */
const ease = (u: number) => { const v = Math.min(1, Math.max(0, u)); return v * v * (3 - 2 * v); };

/**
 * The logo, and one of the squad who comes down from it on to the button. The bottom edge of this element is the
 * floor: put it right on top of the button. Decoration only: nobody has to wait for it.
 */
@Component({
  selector: 'app-squad-greeter',
  standalone: true,
  template: `
    <div #air class="air">
      <img #logo src="assets/img/onyxfit-logo.svg" alt="OnyxFit" (load)="place()" (error)="place()" />
      <svg #stage aria-hidden="true"></svg>
    </div>
    <button #touch type="button" tabindex="-1" aria-hidden="true" (click)="poke()"></button>
  `,
  styles: `
    :host { display: block; position: relative; pointer-events: none; }
    .air, svg { position: absolute; inset: 0; width: 100%; height: 100%; }
    svg { overflow: visible; }
    img { position: absolute; }
    button { position: absolute; bottom: 0; padding: 0; border: none; background: none; pointer-events: auto; }
  `,
})
export class SquadGreeterComponent implements AfterViewInit, OnDestroy {
  /** Something came down on the floor. */
  readonly hit = output<void>();
  readonly who = whoGreets();
  private readonly plan = GREET[this.who];
  private readonly zone = inject(NgZone);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
  private readonly air = viewChild.required<ElementRef<HTMLElement>>('air');
  private readonly logo = viewChild.required<ElementRef<HTMLImageElement>>('logo');
  private readonly stage = viewChild.required<ElementRef<SVGElement>>('stage');
  private readonly touch = viewChild.required<ElementRef<HTMLElement>>('touch');
  private readonly calm = matchMedia('(prefers-reduced-motion: reduce)').matches;
  private clip?: Clip;
  private entering = true;
  /** Seconds the logo still has to slide from where the splash screen had it. */
  private slide = !this.calm && document.querySelector('.splash-screen') ? SLIDE : 0;
  /** From there to here, in pixels. */
  private way = [0, 0];
  private middle = [0, 0];
  /** From here to the middle of the screen, a third of the way down. */
  private home = [0, 0];
  /** Not from 0: the first moment is still the way from standing to hanging or lying. */
  private t = 0.06;
  private last = 0;
  private frame = 0;
  private x = 0;
  private scale = 1;
  private observer?: ResizeObserver;

  ngAfterViewInit() {
    // also when the page is shown again: then it has a size again
    this.observer = new ResizeObserver(() => this.place());
    this.observer.observe(this.host);
  }

  ngOnDestroy() {
    this.observer?.disconnect();
    cancelAnimationFrame(this.frame);
  }

  poke() {
    if (this.entering && this.t < (this.clip?.duration ?? 0)) return; // still on the way down
    this.play(this.plan.poked);
  }

  protected place() {
    const w = this.host.clientWidth, floor = this.host.clientHeight, screen = window.innerHeight, { logo, from, land } = this.plan;
    cancelAnimationFrame(this.frame);
    // on a slow connection the logo comes later, and there is nothing to hang from before that
    if (!w || !floor || !this.logo().nativeElement.complete) return;
    const left = Math.min(w - WIDTH - 12, Math.max(12, w * logo.x - WIDTH / 2)), top = screen * logo.y;
    this.middle = [left + WIDTH / 2, top + HEIGHT / 2];
    this.way = [w / 2 - this.middle[0], screen / 2 - this.middle[1]];
    Object.assign(this.logo().nativeElement.style, { left: `${left}px`, top: `${top}px`, width: `${WIDTH}px`, height: `${HEIGHT}px` });
    const under = floor - top - HEIGHT * BASELINE, over = floor - top - HEIGHT * CAPS;
    // no bigger than in the app's own scenes: drawn larger, the limbs look coarse. Room to hang, and to stand on top
    this.scale = Math.max(0.5, Math.min(1.25, under / 200, (floor - over) / 192));
    this.x = w * land;
    // on a short screen a little higher, clear of their head
    this.home = [this.way[0], Math.min(screen / 3, floor - 196 * this.scale - 16 - HEIGHT / 2) - this.middle[1]];
    if (this.entering) {
      this.clip = new Clip({ cast: [this.who], steps: this.plan.enter, ledge: { x: (left + WIDTH * from - this.x) / this.scale, under: under / this.scale - 4, top: over / this.scale - 4 } });
      if (this.calm) this.t = this.clip.duration;
    }
    const wide = (this.who === 'noa' ? 150 : 84) * this.scale, tall = (this.who === 'noa' ? 70 : 190) * this.scale;
    Object.assign(this.touch().nativeElement.style, { left: `${this.x - wide / 2}px`, width: `${wide}px`, height: `${tall}px` });
    this.draw();
    if (!this.calm) this.run();
  }

  private play(steps: Step[]) {
    this.entering = false;
    this.clip = new Clip({ cast: [this.who], steps });
    this.t = 0;
    this.run();
  }

  private run() {
    cancelAnimationFrame(this.frame);
    this.last = 0;
    this.zone.runOutsideAngular(() => (this.frame = requestAnimationFrame(now => this.tick(now))));
  }

  private tick(now: number) {
    const clip = this.clip, splash = document.querySelector('.splash-screen:not(.exit)');
    if (!clip) return;
    const dt = this.last && !splash ? Math.min(0.1, (now - this.last) / 1000) : 0, before = this.t;
    this.last = now;
    this.frame = requestAnimationFrame(n => this.tick(n));
    if (this.slide > 0) {
      this.slide = Math.max(0, this.slide - dt);
      return this.draw();
    }
    this.t += dt;
    const past = (t: number) => t > before && t <= this.t;
    if (this.entering && past(clip.left)) this.spring();
    if (clip.hits.some(past)) this.hit.emit();
    if (before < clip.duration) this.draw();
    if (this.t <= clip.duration + (this.calm ? 0 : REST)) return;
    cancelAnimationFrame(this.frame);
    if (!this.calm) this.play(this.plan.idle);
  }

  /** The logo gives under them, and springs back when they let go. */
  private sag(): number {
    const [a, b] = this.plan.logo.sag, left = this.clip?.left ?? 0;
    return this.entering && this.t < left ? a + (b - a) * (this.t / left) ** 4 : 0;
  }

  private spring() {
    const b = this.plan.logo.sag[1], at = (k: number, y: number) => ({ transform: `translateY(${y}px) rotate(${b * k}deg)` });
    this.logo().nativeElement.animate([at(1, 0), at(-0.6, -6), at(0.3, 3), at(-0.1, -1), at(0, 0)], { duration: 700, easing: 'ease-out' });
  }

  private draw() {
    const clip = this.clip;
    if (!clip) return;
    const k = ease(this.slide / SLIDE), sag = this.sag(), back = this.entering ? ease((this.t - (clip.hits[0] ?? 0) - SETTLE) / HOME) : 1;
    this.air().nativeElement.style.transform = k ? `translate(${(this.way[0] * k).toFixed(1)}px, ${(this.way[1] * k).toFixed(1)}px)` : '';
    this.logo().nativeElement.style.transform = back ? `translate(${(this.home[0] * back).toFixed(1)}px, ${(this.home[1] * back).toFixed(1)}px)` : sag ? `rotate(${sag.toFixed(2)}deg)` : '';
    // they lean with it, and straighten up just after leaving it
    const lean = !this.entering || this.calm ? 0 : this.t < clip.left ? sag : this.plan.logo.sag[1] * Math.max(0, 1 - (this.t - clip.left) / 0.3);
    // no shadow while there is nothing under them. Our own drawing, without any words in it
    const art = this.entering && this.t < (clip.hits[0] ?? 0) ? clip.figures(this.t).replace(/<ellipse[^>]*opacity="\.08"\/>/, '') : clip.figures(this.t);
    this.stage().nativeElement.innerHTML = `<g transform="rotate(${lean.toFixed(2)} ${this.middle.map(v => v.toFixed(1)).join(' ')}) translate(${this.x.toFixed(1)} ${(this.host.clientHeight - 5 * this.scale).toFixed(1)}) scale(${this.scale.toFixed(3)})">${art}</g>`;
  }
}
