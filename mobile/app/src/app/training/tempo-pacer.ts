import { Injectable, signal } from '@angular/core';

export type TempoPhase = 'ready' | 'lower' | 'hold' | 'drive';

const READY_MS = 2000;
const WORDS: Record<'en' | 'zh', Record<TempoPhase, string>> = {
  en: { ready: 'Ready', lower: 'Slow', hold: 'Hold', drive: 'Drive' },
  zh: { ready: '准备', lower: '慢放', hold: '停', drive: '发力' },
};

/**
 * Paces each rep to the exercise's tempo, [lower, hold, drive] in seconds: a word and a short
 * buzz as each part starts, the rep count as each rep ends. Voice is best effort (a phone may
 * have no voice for the language); the buzz and the on-screen bar always work.
 */
@Injectable({ providedIn: 'root' })
export class TempoPacer {
  readonly phase = signal<TempoPhase | null>(null);
  /** Length of the current part, for the on-screen bar. */
  readonly phaseMs = signal(0);
  /** Changes every part, so the bar can restart. */
  readonly tick = signal(0);
  readonly rep = signal(0);
  readonly target = signal(0);

  voice = localStorage.getItem('tempo_voice') !== '0';

  private timer: ReturnType<typeof setTimeout> | null = null;
  private lang: 'en' | 'zh' = 'en';
  private onDone: ((reps: number) => void) | null = null;

  get running(): boolean {
    return this.phase() !== null;
  }

  start(tempo: [number, number, number], reps: number, lang: 'en' | 'zh', onDone: (reps: number) => void) {
    this.stop();
    this.lang = lang;
    this.onDone = onDone;
    this.rep.set(0);
    this.target.set(Math.max(1, reps));
    this.enter('ready', READY_MS, () => this.repFrom(tempo));
  }

  /** Stops where it is; the reps counted so far are kept for the set. */
  stop() {
    if (this.timer) clearTimeout(this.timer);
    this.timer = null;
    const wasRunning = this.running;
    this.phase.set(null);
    if (wasRunning && typeof speechSynthesis !== 'undefined') speechSynthesis.cancel();
  }

  toggleVoice() {
    this.voice = !this.voice;
    localStorage.setItem('tempo_voice', this.voice ? '1' : '0');
    if (!this.voice && typeof speechSynthesis !== 'undefined') speechSynthesis.cancel();
  }

  private repFrom(tempo: [number, number, number]) {
    const [lower, hold, drive] = tempo;
    this.enter('lower', lower * 1000, () => {
      const up = () =>
        this.enter('drive', drive * 1000, () => {
          const n = this.rep() + 1;
          this.rep.set(n);
          this.buzz(120);
          if (n >= this.target()) {
            this.say(String(n));
            const done = this.onDone;
            this.stop();
            done?.(n);
            return;
          }
          this.say(String(n));
          this.repFrom(tempo);
        });
      if (hold > 0) this.enter('hold', hold * 1000, up);
      else up();
    });
  }

  private enter(phase: TempoPhase, ms: number, then: () => void) {
    this.phase.set(phase);
    this.phaseMs.set(ms);
    this.tick.update(t => t + 1);
    // the rep count is said as a rep ends; the next "slow" would talk over it
    if (!(phase === 'lower' && this.rep() > 0)) this.say(WORDS[this.lang][phase]);
    this.buzz(40);
    this.timer = setTimeout(then, ms);
  }

  private say(text: string) {
    this.utter(text, this.lang, 1.15);
  }

  /** Says a sentence, with the same voice switch. Resolves when it has been said, or at once with the voice off. */
  speak(text: string, lang: 'en' | 'zh'): Promise<void> {
    return new Promise(resolve => {
      const u = this.utter(text, lang, 1.05);
      if (!u) return resolve();
      // some phones never report the end
      const timer = setTimeout(resolve, 1500 + text.length * (lang === 'zh' ? 260 : 90));
      u.onend = u.onerror = () => {
        clearTimeout(timer);
        resolve();
      };
    });
  }

  /** Stop talking. */
  hush() {
    if (typeof speechSynthesis !== 'undefined') speechSynthesis.cancel();
  }

  private utter(text: string, lang: 'en' | 'zh', rate: number): SpeechSynthesisUtterance | null {
    if (!this.voice || typeof speechSynthesis === 'undefined' || typeof SpeechSynthesisUtterance === 'undefined') return null;
    const u = new SpeechSynthesisUtterance(text);
    u.lang = lang === 'zh' ? 'zh-CN' : 'en-US';
    u.rate = rate;
    speechSynthesis.cancel();
    speechSynthesis.speak(u);
    return u;
  }

  private buzz(ms: number) {
    if (typeof navigator !== 'undefined' && 'vibrate' in navigator) {
      try {
        navigator.vibrate(ms);
      } catch {
        // not allowed before the user has touched the page; the bar still shows
      }
    }
  }

  word(phase: TempoPhase): string {
    return WORDS[this.lang][phase];
  }
}
