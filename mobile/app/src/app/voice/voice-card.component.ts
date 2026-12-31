import { Component, OnDestroy, OnInit, inject, input, output, signal } from '@angular/core';
import { CommonModule } from '@angular/common';
import { IonIcon, IonSpinner } from '@ionic/angular/standalone';
import { addIcons } from 'ionicons';
import { close, mic, volumeHighOutline, volumeMuteOutline } from 'ionicons/icons';
import { I18n, TPipe } from '../i18n/i18n.service';
import { ConsentCheckComponent } from '../legal/consent-check.component';
import { ListenError, Listener } from './listener';

export interface VoiceReply {
  /** What the user said, shown so a mishearing is easy to see. */
  heard?: string;
  text: string;
  actions?: { id: string; label: string; primary?: boolean }[];
  tone?: 'good' | 'warn';
  /** Waiting for the coach. */
  busy?: boolean;
  /** Written by the AI, so it says so. */
  ai?: boolean;
}

const AGREED = 'voice_agreed';

/** The user has ticked the box about the phone's speech service. */
export function voiceAgreed(): boolean {
  return localStorage.getItem(AGREED) === '1';
}

/**
 * The card that listens: asks once for agreement, shows the words as they are heard, hands them over,
 * then shows what came of them. What the words mean is up to the page that opened it.
 */
@Component({
  selector: 'app-voice-card',
  standalone: true,
  imports: [CommonModule, IonIcon, IonSpinner, TPipe, ConsentCheckComponent],
  template: `
    <section class="card" [class.warn]="reply()?.tone === 'warn'" aria-live="polite">
      <button type="button" class="corner" (click)="closed.emit()" [attr.aria-label]="'common.close' | t"><ion-icon name="close"></ion-icon></button>

      <ng-container *ngIf="state() === 'consent'">
        <h2>{{ 'v.consentTitle' | t }}</h2>
        <p class="body">{{ 'v.consentBody' | t }}</p>
        <app-consent-check [(checked)]="agreed">{{ 'v.consentCheck' | t }}</app-consent-check>
        <button type="button" class="main wide" [disabled]="!agreed()" (click)="agree()">{{ 'v.start' | t }}</button>
      </ng-container>

      <!-- listening for the answer to a question: the question and its buttons stay -->
      <ng-container *ngIf="state() === 'listening' && answering() && reply() as r">
        <p class="text">{{ r.text }}</p>
        <p class="heard said">{{ words() || ('v.listening' | t) }}</p>
        <div class="acts">
          <button type="button" *ngFor="let a of r.actions" [class.main]="a.primary" (click)="tap(a.id)">{{ a.label }}</button>
          <span class="gap"></span>
          <button type="button" class="small dark on" (click)="listener.finish()" [attr.aria-label]="'v.stop' | t"><ion-icon name="mic"></ion-icon></button>
        </div>
      </ng-container>

      <ng-container *ngIf="state() === 'listening' && !(answering() && reply())">
        <p class="live" [class.empty]="!words()">{{ words() || ('v.listening' | t) }}</p>
        <p class="hint" *ngIf="!words() && hint()">{{ hint() }}</p>
        <button type="button" class="round on" (click)="listener.finish()" [attr.aria-label]="'v.stop' | t"><ion-icon name="mic"></ion-icon></button>
      </ng-container>

      <ng-container *ngIf="state() === 'error'">
        <p class="live">{{ 'v.error.' + error() | t }}</p>
        <button type="button" class="round" (click)="listen()" [attr.aria-label]="'v.speak' | t"><ion-icon name="mic"></ion-icon></button>
      </ng-container>

      <ng-container *ngIf="state() === 'reply' && reply() as r">
        <p class="heard" *ngIf="r.heard">“{{ r.heard }}”<span class="ai" *ngIf="r.ai">{{ 'ai.tag' | t }}</span></p>
        <p class="text" *ngIf="!r.busy">{{ r.text }}</p>
        <ion-spinner name="dots" *ngIf="r.busy"></ion-spinner>
        <div class="acts" *ngIf="!r.busy">
          <button type="button" *ngFor="let a of r.actions" [class.main]="a.primary" (click)="tap(a.id)">{{ a.label }}</button>
          <span class="gap"></span>
          <button type="button" class="small" *ngIf="speaks()" (click)="toggleVoice.emit()" [attr.aria-label]="'v.aloud' | t" [attr.aria-pressed]="aloud()">
            <ion-icon [name]="aloud() ? 'volume-high-outline' : 'volume-mute-outline'"></ion-icon>
          </button>
          <button type="button" class="small dark" (click)="listen()" [attr.aria-label]="'v.speak' | t"><ion-icon name="mic"></ion-icon></button>
        </div>
      </ng-container>
    </section>
  `,
  styleUrls: ['./voice-card.component.scss'],
})
export class VoiceCardComponent implements OnInit, OnDestroy {
  readonly reply = input<VoiceReply | null>(null);
  readonly hint = input('');
  /** The page reads its answers out, so show the switch for it. */
  readonly speaks = input(false);
  readonly aloud = input(false);

  readonly started = output<void>();
  readonly heard = output<string>();
  readonly act = output<string>();
  readonly toggleVoice = output<void>();
  readonly closed = output<void>();

  readonly state = signal<'consent' | 'listening' | 'reply' | 'error'>('consent');
  readonly words = signal('');
  readonly answering = signal(false);
  readonly error = signal<ListenError | 'nothing'>('failed');
  readonly agreed = signal(false);
  readonly listener = inject(Listener);
  private readonly i18n = inject(I18n);
  private turn = 0;

  constructor() {
    addIcons({ close, mic, volumeHighOutline, volumeMuteOutline });
  }

  ngOnInit() {
    if (voiceAgreed()) this.listen();
  }

  ngOnDestroy() {
    this.turn++;
    this.listener.cancel();
  }

  agree() {
    if (!this.agreed()) return;
    localStorage.setItem(AGREED, '1');
    this.listen();
  }

  /** A button instead of words: stop listening. */
  tap(id: string) {
    this.turn++;
    this.listener.cancel();
    this.state.set('reply');
    this.act.emit(id);
  }

  /** @param answering a question is on the card, so keep it there */
  async listen(answering = false) {
    const turn = ++this.turn;
    this.answering.set(answering);
    this.words.set('');
    this.state.set('listening');
    this.started.emit();
    try {
      const text = await this.listener.listen(this.i18n.lang(), t => turn === this.turn && this.words.set(t));
      if (turn !== this.turn) return;
      if (text) {
        this.state.set('reply');
        this.heard.emit(text);
      } else if (this.reply()) {
        // a question was asked and nobody answered: leave it on the screen with its buttons
        this.state.set('reply');
      } else {
        this.error.set('nothing');
        this.state.set('error');
      }
    } catch (e) {
      if (turn !== this.turn) return;
      this.error.set(e === 'denied' ? 'denied' : 'failed');
      this.state.set('error');
    }
  }
}
