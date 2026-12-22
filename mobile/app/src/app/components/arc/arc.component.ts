import { ChangeDetectionStrategy, Component, ElementRef, Input, OnDestroy, OnInit, signal } from '@angular/core';

const RADIUS = 14;

/** The stroke's path and length at a width: a quarter turn up, then level. */
export function arcPath(width: number, stroke: number): { d: string; length: number; height: number } {
  const inset = stroke / 2;
  const height = RADIUS + stroke;
  const level = Math.max(0, width - 2 * inset - RADIUS);
  return {
    d: `M${inset} ${inset + RADIUS}A${RADIUS} ${RADIUS} 0 0 1 ${inset + RADIUS} ${inset}h${level}`,
    length: (Math.PI * RADIUS) / 2 + level,
    height,
  };
}

/**
 * OnyxFit's progress line: the stroke of the logo that runs from the x into the F. It climbs, then
 * holds level, and fills along its length. Used wherever something is measured against a target.
 */
@Component({
  selector: 'app-arc',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (width()) {
      <svg [attr.width]="width()" [attr.height]="path.height" aria-hidden="true">
        <path class="track" [attr.d]="path.d" [attr.stroke-width]="stroke" />
        @if (share > 0) {
          <path class="fill" [class.over]="value > 100" [attr.d]="path.d" [attr.stroke-width]="stroke"
                [attr.stroke-dasharray]="share * path.length + ' ' + (path.length + 20)" />
        }
      </svg>
    }
  `,
  styles: `
    :host { display: block; width: 100%; min-height: 20px; line-height: 0; }
    path { fill: none; stroke-linecap: round; }
    .track { stroke: var(--arc-track, var(--line)); }
    .fill { stroke: var(--arc-fill, var(--ink)); transition: stroke-dasharray 0.6s cubic-bezier(0.16, 1, 0.3, 1); }
    @media (prefers-reduced-motion: reduce) { .fill { transition: none; } }
  `,
})
export class ArcComponent implements OnInit, OnDestroy {
  /** Percent of the target; anything over 100 fills the line. */
  @Input() value = 0;
  @Input() stroke = 6;

  readonly width = signal(0);
  private observer?: ResizeObserver;

  constructor(private host: ElementRef<HTMLElement>) {}

  ngOnInit() {
    this.observer = new ResizeObserver(([e]) => this.width.set(Math.round(e.contentRect.width)));
    this.observer.observe(this.host.nativeElement);
  }

  ngOnDestroy() {
    this.observer?.disconnect();
  }

  get path() {
    return arcPath(this.width(), this.stroke);
  }

  get share(): number {
    return Math.max(0, Math.min(1, (this.value || 0) / 100));
  }
}
