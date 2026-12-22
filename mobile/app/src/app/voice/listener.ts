import { Injectable, InjectionToken, inject } from '@angular/core';
import { Capacitor, PluginListenerHandle } from '@capacitor/core';
import { SpeechRecognition as NativeSpeech } from '@capacitor-community/speech-recognition';

/** 'denied': no microphone or speech permission. 'failed': the phone's speech service did not work. */
export type ListenError = 'denied' | 'failed';

/** Stop this long after the last new word: people report a set in one breath. */
const AFTER_WORDS_MS = 1500;
/** Give up when nothing is said. */
const NO_WORDS_MS = 7000;
/** The last words can come after the microphone is off. */
const SETTLE_MS = 700;

/** The part of the browser's speech recognition used here; TypeScript has no types for it. */
interface WebSpeech {
  lang: string;
  interimResults: boolean;
  continuous: boolean;
  onresult: ((e: { results: ArrayLike<ArrayLike<{ transcript: string }>> }) => void) | null;
  onerror: ((e: { error: string }) => void) | null;
  onend: (() => void) | null;
  start(): void;
  stop(): void;
  abort(): void;
}
type WebSpeechClass = new () => WebSpeech;

export const WEB_SPEECH = new InjectionToken<WebSpeechClass | null>('web speech recognition', {
  providedIn: 'root',
  factory: () => {
    const w = window as unknown as { SpeechRecognition?: WebSpeechClass; webkitSpeechRecognition?: WebSpeechClass };
    return w.SpeechRecognition ?? w.webkitSpeechRecognition ?? null;
  },
});

/**
 * Turns one short phrase into text with the speech service the phone or browser already has. We never
 * get the sound; that service (Apple's, Google's or the phone maker's) may process it on its servers,
 * which is why the user agrees first.
 */
@Injectable({ providedIn: 'root' })
export class Listener {
  private readonly web = inject(WEB_SPEECH);
  private readonly native = Capacitor.isNativePlatform();
  private stopNow: (() => void) | null = null;
  private dropped = false;

  readonly supported = this.native || !!this.web;

  /** The phrase, or '' when nothing was said or it was cancelled. Rejects with a ListenError. */
  async listen(lang: 'en' | 'zh', partial: (text: string) => void): Promise<string> {
    this.cancel();
    this.dropped = false;
    // someone's own English or Chinese is understood better than a default one
    const own = navigator.language ?? '';
    const locale = own.toLowerCase().startsWith(lang + '-') ? own : lang === 'zh' ? 'zh-CN' : 'en-US';
    const text = await (this.native ? this.nativeListen(locale, partial) : this.webListen(locale, partial));
    return this.dropped ? '' : text.trim();
  }

  /** Stop and use what was heard so far. */
  finish() {
    this.stopNow?.();
  }

  cancel() {
    if (!this.stopNow) return;
    this.dropped = true;
    this.stopNow();
  }

  private webListen(locale: string, partial: (text: string) => void): Promise<string> {
    return new Promise((resolve, reject: (e: ListenError) => void) => {
      if (!this.web) {
        reject('failed');
        return;
      }
      const speech = new this.web();
      speech.lang = locale;
      speech.interimResults = true;
      speech.continuous = false;
      let text = '';
      let error: ListenError | null = null;
      let timer = setTimeout(() => speech.stop(), NO_WORDS_MS);
      const end = () => {
        clearTimeout(timer);
        speech.onend = speech.onresult = speech.onerror = null;
        this.stopNow = null;
        if (error) reject(error);
        else resolve(text);
      };
      speech.onresult = e => {
        text = Array.from(e.results).map(r => r[0].transcript).join('');
        partial(text);
        clearTimeout(timer);
        timer = setTimeout(() => speech.stop(), AFTER_WORDS_MS);
      };
      speech.onerror = e => {
        if (e.error === 'not-allowed' || e.error === 'service-not-allowed' || e.error === 'audio-capture') error = 'denied';
        else if (e.error !== 'no-speech' && e.error !== 'aborted') error = 'failed';
      };
      speech.onend = end;
      this.stopNow = () => {
        speech.stop();
        // some browsers never say they ended
        clearTimeout(timer);
        timer = setTimeout(end, SETTLE_MS);
      };
      try {
        speech.start();
      } catch {
        error = 'failed';
        end();
      }
    });
  }

  private async nativeListen(locale: string, partial: (text: string) => void): Promise<string> {
    const { available } = await NativeSpeech.available().catch(() => ({ available: false }));
    if (!available) throw 'failed' satisfies ListenError;
    let permission = await NativeSpeech.checkPermissions();
    if (permission.speechRecognition !== 'granted') permission = await NativeSpeech.requestPermissions();
    if (permission.speechRecognition !== 'granted') throw 'denied' satisfies ListenError;

    const handles: PluginListenerHandle[] = [];
    let timer: ReturnType<typeof setTimeout> | undefined;
    try {
      return await new Promise<string>((resolve, reject: (e: ListenError) => void) => {
        let text = '';
        let stopping = false;
        const settle = () => {
          stopping = true;
          clearTimeout(timer);
          timer = setTimeout(() => resolve(text), SETTLE_MS);
        };
        const stop = () => {
          if (stopping) return;
          settle();
          NativeSpeech.stop().catch(() => undefined);
        };
        this.stopNow = stop;
        const wait = (ms: number) => {
          clearTimeout(timer);
          timer = setTimeout(stop, ms);
        };
        (async () => {
          handles.push(
            await NativeSpeech.addListener('partialResults', ({ matches }) => {
              // the final result can come empty after good partial ones
              if (!matches?.[0] || matches[0] === text) return;
              text = matches[0];
              partial(text);
              if (stopping) settle();
              else wait(AFTER_WORDS_MS);
            })
          );
          handles.push(
            await NativeSpeech.addListener('listeningState', ({ status }) => {
              if (status === 'stopped' && !stopping) settle();
            })
          );
          wait(NO_WORDS_MS);
          await NativeSpeech.start({ language: locale, partialResults: true, popup: false, maxResults: 1 });
        })().catch(() => {
          // an error after the start is only the end of listening; one before it is a failure
          if (text || stopping) settle();
          else reject('failed');
        });
      });
    } finally {
      clearTimeout(timer);
      this.stopNow = null;
      handles.forEach(h => h.remove());
    }
  }
}
