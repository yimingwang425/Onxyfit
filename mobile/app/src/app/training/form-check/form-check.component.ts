import { ChangeDetectionStrategy, Component, ElementRef, EventEmitter, Input, NgZone, OnDestroy, Output, ViewChild, inject, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { IonIcon } from '@ionic/angular/standalone';
import { addIcons } from 'ionicons';
import { checkmarkCircle, closeOutline, lockClosedOutline, phonePortraitOutline, alertCircle, cameraReverseOutline, bodyOutline, resizeOutline } from 'ionicons/icons';
import { I18n, TPipe } from '../../i18n/i18n.service';
import { FORM_CHECK, FormAnalyzer, FrameState, Landmark, Summary } from './pose-analysis';
import { PoseModel, loadPoseModel } from './pose-model';
import { MoveDemoComponent } from '../demo/move-demo.component';

type Stage = 'intro' | 'loading' | 'live' | 'summary' | 'error';

/** The side of the body the camera sees, drawn over the video as it is tracked. */
const BONES: [number, number][] = [
  [11, 13], [13, 15], [11, 23], [23, 25], [25, 27], [27, 29], [29, 31], [27, 31], [11, 12], [23, 24],
  [12, 14], [14, 16], [12, 24], [24, 26], [26, 28], [28, 30], [30, 32], [28, 32],
];

/**
 * Camera form check (Beta): counts reps and points out the one or two things to fix, analysed on
 * the phone. Nothing is uploaded or saved, and nothing it finds changes the plan's progression.
 */
@Component({
  selector: 'app-form-check',
  standalone: true,
  imports: [CommonModule, IonIcon, TPipe, MoveDemoComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './form-check.component.html',
  styleUrls: ['./form-check.component.scss'],
})
export class FormCheckComponent implements OnDestroy {
  @Input({ required: true }) exercise!: string;
  @Input() name = '';
  @Input() tempo: [number, number, number] | null = null;
  /** The reps counted, to put in the set (null when closed without using them). */
  @Output() done = new EventEmitter<number | null>();

  @ViewChild('video') videoRef?: ElementRef<HTMLVideoElement>;
  @ViewChild('overlay') overlayRef?: ElementRef<HTMLCanvasElement>;

  private readonly zone = inject(NgZone);
  readonly i18n = inject(I18n);

  readonly stage = signal<Stage>('intro');
  readonly live = signal<FrameState | null>(null);
  readonly lost = signal(false);
  readonly summary = signal<Summary | null>(null);
  readonly error = signal('');
  readonly back = signal(false);
  /** The camera picture's width over height, so the stage and its overlays fit the picture. */
  readonly ratio = signal(3 / 4);

  private stream: MediaStream | null = null;
  private model: PoseModel | null = null;
  private analyzer: FormAnalyzer | null = null;
  private frame = 0;
  private started = 0;
  /** Whether the body was measurable, frame by frame, over the last two seconds. */
  private recent: { t: number; seen: boolean }[] = [];
  private wake: { release(): Promise<void> } | null = null;

  constructor() {
    addIcons({ checkmarkCircle, closeOutline, lockClosedOutline, phonePortraitOutline, alertCircle, cameraReverseOutline, bodyOutline, resizeOutline });
  }

  static supports(exercise: string): boolean {
    return !!FORM_CHECK[exercise];
  }

  get family() {
    return FORM_CHECK[this.exercise];
  }

  async start() {
    this.stage.set('loading');
    try {
      const [model, stream] = await Promise.all([
        loadPoseModel(),
        navigator.mediaDevices.getUserMedia({
          audio: false,
          video: { facingMode: this.back() ? 'environment' : 'user', width: { ideal: 640 }, height: { ideal: 480 } },
        }),
      ]);
      this.model = model;
      this.stream = stream;
      this.stage.set('live');
      // the video element exists once the live stage renders
      await new Promise(r => setTimeout(r));
      const video = this.videoRef!.nativeElement;
      video.srcObject = stream;
      await video.play();
      this.ratio.set(video.videoWidth / video.videoHeight || 3 / 4);
      this.analyzer = new FormAnalyzer(this.exercise, this.ratio(), this.tempo);
      this.started = performance.now();
      this.recent = [];
      this.keepAwake();
      this.zone.runOutsideAngular(() => this.loop());
    } catch (e) {
      this.stop();
      const name = (e as { name?: string })?.name;
      this.error.set(name === 'NotAllowedError' || name === 'SecurityError' ? 'fc.err.permission' : name === 'NotFoundError' ? 'fc.err.camera' : 'fc.err.model');
      this.stage.set('error');
    }
  }

  private loop() {
    const video = this.videoRef?.nativeElement;
    if (!video || !this.model || !this.analyzer) return;
    const now = performance.now();
    let landmarks: Landmark[] | null = null;
    if (video.readyState >= 2) {
      landmarks = this.model.detect(video, now);
      const prev = this.live();
      const state = this.analyzer.push((now - this.started) / 1000, landmarks);
      this.recent.push({ t: now, seen: state.seen });
      while (this.recent.length && now - this.recent[0].t > 2000) this.recent.shift();
      this.draw(landmarks, video);
      // nobody in view, or the body cut off at the edge for a good part of each rep
      const missed = this.recent.filter(r => !r.seen).length;
      const lost = now - this.started > 1500 && missed > this.recent.length * 0.3;
      if (!prev || prev.reps !== state.reps || prev.turnSideways !== state.turnSideways || Math.abs(prev.progress - state.progress) > 0.04 || lost !== this.lost()) {
        if (prev && state.reps > prev.reps) navigator.vibrate?.(30);
        this.zone.run(() => {
          this.live.set(state);
          this.lost.set(lost);
        });
      }
    }
    this.frame = requestAnimationFrame(() => this.loop());
  }

  /** The tracked body over the video, so the user sees what the camera sees. */
  private draw(lm: Landmark[] | null, video: HTMLVideoElement) {
    const canvas = this.overlayRef?.nativeElement;
    if (!canvas) return;
    if (canvas.width !== video.videoWidth) {
      canvas.width = video.videoWidth;
      canvas.height = video.videoHeight;
    }
    const g = canvas.getContext('2d');
    if (!g) return;
    g.clearRect(0, 0, canvas.width, canvas.height);
    if (!lm) return;
    const w = canvas.width;
    const h = canvas.height;
    const ok = (i: number) => (lm[i].visibility ?? 1) > 0.5;
    g.lineWidth = Math.max(3, w / 160);
    g.lineCap = 'round';
    for (const [a, b] of BONES) {
      if (!ok(a) || !ok(b)) continue;
      // the side away from the camera is guessed by the model: draw it fainter
      g.strokeStyle = a % 2 === 0 && b % 2 === 0 ? 'rgba(255,255,255,.35)' : 'rgba(255,255,255,.9)';
      g.beginPath();
      g.moveTo(lm[a].x * w, lm[a].y * h);
      g.lineTo(lm[b].x * w, lm[b].y * h);
      g.stroke();
    }
    g.fillStyle = '#ff6a13';
    for (const i of [11, 13, 15, 23, 25, 27, 12, 14, 16, 24, 26, 28]) {
      if (!ok(i)) continue;
      g.beginPath();
      g.arc(lm[i].x * w, lm[i].y * h, g.lineWidth * 1.3, 0, Math.PI * 2);
      g.fill();
    }
  }

  finish() {
    const s = this.analyzer?.summary() ?? null;
    this.stop();
    this.summary.set(s);
    this.stage.set('summary');
  }

  use() {
    const s = this.summary();
    this.done.emit(s && s.reps.length ? s.reps.length : null);
  }

  close() {
    this.stop();
    this.done.emit(null);
  }

  again() {
    this.summary.set(null);
    this.live.set(null);
    this.start();
  }

  toggleCamera() {
    this.back.set(!this.back());
  }

  /** The words for one finding, in the user's language. */
  finding(f: { key: string; params: Record<string, string | number> }): string {
    const specific = `fc.f.${f.key}.${this.family}`;
    const text = this.i18n.t(specific, f.params);
    return text !== specific ? text : this.i18n.t(`fc.f.${f.key}`, f.params);
  }

  /** A word for how the last rep went, shown big for a moment. */
  lastRep(state: FrameState | null): string {
    const r = state?.last;
    if (!r) return '';
    return r.faults.length ? this.i18n.t(`fc.short.${r.faults[0]}`) : r.full ? this.i18n.t('fc.short.good') : this.i18n.t('fc.short.partial');
  }

  private async keepAwake() {
    try {
      this.wake = (await (navigator as unknown as { wakeLock?: { request(t: 'screen'): Promise<{ release(): Promise<void> }> } }).wakeLock?.request('screen')) ?? null;
    } catch {
      this.wake = null;
    }
  }

  private stop() {
    cancelAnimationFrame(this.frame);
    this.stream?.getTracks().forEach(t => t.stop());
    this.stream = null;
    this.wake?.release().catch(() => undefined);
    this.wake = null;
  }

  ngOnDestroy() {
    this.stop();
  }
}
