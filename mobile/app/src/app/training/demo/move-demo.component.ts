import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Input,
  NgZone,
  OnChanges,
  OnDestroy,
  AfterViewInit,
  ViewChild,
  ViewEncapsulation,
  computed,
  inject,
  signal,
} from '@angular/core';
import { CommonModule } from '@angular/common';
import { I18n, TPipe } from '../../i18n/i18n.service';
import { DEMOS } from './demos';
import { DEMO_CSS, Demo, Muscle, Phase, Prepared, frameAt, phases, prepare, render } from './rig';

/**
 * An exercise drawn by the app and moving at the exercise's own tempo: the target muscles light up
 * as they work, and the one or two things worth watching are drawn over the figure.
 * Pauses when off screen or tapped; shows one still frame when the user prefers less motion.
 */
@Component({
  selector: 'app-move-demo',
  standalone: true,
  imports: [CommonModule, TPipe],
  encapsulation: ViewEncapsulation.None,
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="move-demo" *ngIf="demo" [class.compact]="compact">
      <button type="button" class="md-stage" (click)="toggle()" [attr.aria-label]="(playing() ? 'md.pause_' : 'md.play') | t">
        <svg #svg class="md-svg" [attr.viewBox]="prep?.viewBox" role="img" [attr.aria-label]="label"></svg>
        <span class="md-paused" *ngIf="!playing()" aria-hidden="true">
          <svg viewBox="0 0 24 24"><path d="M8 5v14l11-7z" /></svg>
        </span>
      </button>
      <div class="md-tempo" *ngIf="steps.length">
        <span *ngFor="let s of steps" [class.on]="phase() === s.phase">{{ 'md.' + s.phase | t: { s: s.seconds } }}</span>
      </div>
      <p class="md-cue" *ngIf="cue() as c"><span class="md-dot"></span>{{ c }}</p>
    </div>
  `,
  styles: [
    DEMO_CSS +
      `
app-move-demo { display: block; }
.move-demo { display: flex; flex-direction: column; gap: 6px; }
.md-stage { position: relative; display: block; width: 100%; aspect-ratio: 4 / 3; padding: 0; border: 0; border-radius: 14px; background: var(--fill, #f3f3f3); overflow: hidden; cursor: pointer; }
.move-demo.compact .md-stage { aspect-ratio: 2 / 1; }
.md-paused { position: absolute; right: 10px; bottom: 10px; width: 30px; height: 30px; border-radius: 50%; background: rgba(0, 0, 0, .55); display: grid; place-items: center; }
.md-paused svg { width: 16px; height: 16px; fill: #fff; }
.md-tempo { display: flex; gap: 4px; }
.md-tempo span { flex: 1; text-align: center; font-size: 12px; line-height: 22px; border-radius: 6px; color: var(--ink-2, #5e5e5e); background: var(--fill, #f3f3f3); transition: background .15s, color .15s; }
.md-tempo span.on { background: var(--ink, #111); color: var(--bg, #fff); font-weight: 600; }
.md-cue { margin: 0; font-size: 13px; line-height: 1.4; color: var(--ink, #111); display: flex; gap: 8px; align-items: baseline; min-height: 2.8em; }
.md-dot { flex: none; width: 8px; height: 8px; border-radius: 50%; background: var(--md-cue, #276ef1); transform: translateY(-1px); }
`,
  ],
})
export class MoveDemoComponent implements OnChanges, AfterViewInit, OnDestroy {
  /** The exercise's library id. */
  @Input() exercise = '';
  /** Seconds down, paused and up, from the exercise guide. */
  @Input() tempo: [number, number, number] | null = null;
  /** The muscles to light up (the guide's target list). */
  @Input() muscles: string[] = [];
  /** A wider, shorter stage for the workout screen. */
  @Input() compact = false;

  @ViewChild('svg') svg?: ElementRef<SVGSVGElement>;

  private readonly zone = inject(NgZone);
  private readonly host = inject(ElementRef<HTMLElement>);
  private readonly i18n = inject(I18n);

  demo: Demo | null = null;
  prep: Prepared | null = null;
  steps: { phase: Phase; seconds: number }[] = [];
  label = '';

  readonly playing = signal(true);
  readonly phase = signal<Phase>('rest');
  private readonly rep = signal(0);
  private readonly cueTexts = signal<{ en: string; zh: string }[]>([]);
  /** One teaching cue at a time, changing every two reps. */
  readonly cue = computed(() => {
    const all = this.cueTexts();
    if (!all.length) return '';
    const c = all[Math.floor(this.rep() / 2) % all.length];
    return this.i18n.lang() === 'zh' ? c.zh : c.en;
  });

  private frame = 0;
  private started = 0;
  private elapsed = 0;
  private visible = true;
  private reduced = false;
  private observer?: IntersectionObserver;
  private readonly onVisibility = () => this.schedule();

  ngOnChanges() {
    this.demo = DEMOS[this.exercise] ?? null;
    this.prep = this.demo ? prepare(this.demo, this.compact ? 2 : 4 / 3) : null;
    this.steps = this.demo ? phases(this.demo, this.tempo).filter(p => p.phase !== 'rest' && !(p.phase === 'pause' && p.seconds < 0.3)) : [];
    if (this.demo?.first === 'hold') this.steps = [];
    this.steps = this.steps.map(s => ({ phase: s.phase, seconds: Math.round(s.seconds * 10) / 10 }));
    this.cueTexts.set((this.demo?.cues ?? []).map(c => c.text).filter(t => t.en));
    this.label = this.i18n.t('md.label');
    this.elapsed = 0;
    this.started = 0;
    this.draw(this.reduced ? this.stillTime() : 0);
  }

  ngAfterViewInit() {
    this.reduced = typeof matchMedia === 'function' && matchMedia('(prefers-reduced-motion: reduce)').matches;
    if (this.reduced) this.playing.set(false);
    if (typeof IntersectionObserver === 'function') {
      this.observer = new IntersectionObserver(entries => {
        this.visible = entries.some(e => e.isIntersecting);
        this.schedule();
      });
      this.observer.observe(this.host.nativeElement);
    }
    document.addEventListener('visibilitychange', this.onVisibility);
    this.draw(this.reduced ? this.stillTime() : 0);
    this.schedule();
  }

  ngOnDestroy() {
    cancelAnimationFrame(this.frame);
    this.observer?.disconnect();
    document.removeEventListener('visibilitychange', this.onVisibility);
  }

  toggle() {
    this.playing.set(!this.playing());
    this.started = 0;
    this.schedule();
  }

  /** Run the loop only while playing, on screen and in a visible tab. */
  private schedule() {
    cancelAnimationFrame(this.frame);
    if (!this.playing() || !this.visible || document.hidden || !this.demo) return;
    this.zone.runOutsideAngular(() => {
      const tick = (now: number) => {
        if (!this.started) this.started = now - this.elapsed * 1000;
        this.elapsed = (now - this.started) / 1000;
        this.draw(this.elapsed);
        this.frame = requestAnimationFrame(tick);
      };
      this.frame = requestAnimationFrame(tick);
    });
  }

  /** The time of the hardest point of the rep, for a still picture. */
  private stillTime(): number {
    if (!this.demo) return 0;
    const ph = phases(this.demo, this.tempo);
    let t = 0;
    for (const p of ph) {
      t += p.seconds;
      if (p.to === 1) return t;
    }
    return 0;
  }

  private draw(seconds: number) {
    const el = this.svg?.nativeElement;
    if (!el || !this.demo || !this.prep) return;
    const f = frameAt(this.demo, this.tempo, seconds);
    el.innerHTML = render(this.demo, this.prep, f, this.muscles as Muscle[]);
    if (f.phase !== this.phase() || f.rep !== this.rep()) {
      this.zone.run(() => {
        this.phase.set(f.phase);
        this.rep.set(f.rep);
      });
    }
  }
}
