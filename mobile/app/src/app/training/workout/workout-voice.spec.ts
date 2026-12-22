import { TestBed } from '@angular/core/testing';
import { HttpErrorResponse } from '@angular/common/http';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { WEB_SPEECH } from '../../voice/listener';
import { VoiceCardComponent } from '../../voice/voice-card.component';
import { CoachService } from '../../services/coach.service';
import { TrainingService } from '../../services/training.service';
import { WorkoutPage } from './workout.page';

const exercise = (id: string, en: string, zh: string, more = {}) => ({
  id, name: { en, zh }, cues: { en: '', zh: '' }, sets: 3, low: 6, high: 10, load: 'weight', weightKg: 60, reps: 8, seconds: null,
  restSeconds: 90, step: 2.5, perHand: false, perSide: false, done: [], planned: true, settings: {}, params: {}, ...more,
});

/** A browser speech service that hears whatever the test says. */
class FakeSpeech {
  static last: FakeSpeech;
  onresult: ((e: unknown) => void) | null = null;
  onerror: ((e: unknown) => void) | null = null;
  onend: (() => void) | null = null;
  constructor() {
    FakeSpeech.last = this;
  }
  start() {}
  stop() {
    this.onend?.();
  }
  abort() {}
  say(transcript: string) {
    this.onresult?.({ results: [[{ transcript }]] });
    this.onend?.();
  }
}

describe('Talking to the workout', () => {
  let page: WorkoutPage;
  let training: jasmine.SpyObj<TrainingService>;
  let coach: jasmine.SpyObj<CoachService>;

  beforeEach(() => {
    localStorage.setItem('tempo_voice', '0');
    localStorage.setItem('lang', 'zh');
    training = jasmine.createSpyObj('TrainingService', ['day', 'guides', 'logSet', 'deleteSet', 'alternatives', 'finish']);
    coach = jasmine.createSpyObj('CoachService', ['send']);
    training.day.and.returnValue(of({ unit: 'kg', exercises: [exercise('press', 'Bench press', '卧推'), exercise('row', 'Row', '划船', { weightKg: 40, reps: 10 })] }) as never);
    training.guides.and.returnValue(of({}));
    training.logSet.and.callFake(((_: string, setIndex: number, done: object) => of({ setIndex, weightKg: null, reps: null, seconds: null, ...done })) as never);
    training.deleteSet.and.returnValue(of(undefined));
    training.alternatives.and.returnValue(of([]));
    TestBed.configureTestingModule({
      imports: [WorkoutPage],
      providers: [provideRouter([]), { provide: TrainingService, useValue: training }, { provide: CoachService, useValue: coach }, { provide: WEB_SPEECH, useValue: FakeSpeech }],
    });
    page = TestBed.createComponent(WorkoutPage).componentInstance;
    page.ionViewWillEnter();
    page.voice.start();
  });

  afterEach(() => {
    page.ngOnDestroy();
    ['tempo_voice', 'lang', 'voice_agreed'].forEach(k => localStorage.removeItem(k));
  });

  const logged = () => training.logSet.calls.allArgs().map(a => [a[0], a[1], a[2].weightKg, a[2].reps]);
  const done = (i = 0) => page.day!.exercises[i].done.map(s => [s.weightKg, s.reps]);
  /** As if the last set was a while ago. */
  const later = () => ((page as unknown as { lastLogged: { at: number } }).lastLogged.at -= 60_000);
  const says = () => page.voice.reply()?.text ?? '';

  it('logs a clear set at once, reads it back and rests', () => {
    page.voice.hear('60公斤8个');
    expect(logged()).toEqual([['press', 0, 60, 8]]);
    expect(says()).toContain('第 1 组记好了');
    expect(page.resting).toBeTrue();
  });

  it('asks first when it may have misheard, and logs nothing until the answer', () => {
    page.voice.hear('16公斤8个');
    expect(logged()).toEqual([]);
    page.voice.hear('不对');
    expect(logged()).toEqual([]);
    page.voice.hear('六十八个');
    expect(says()).toContain('60');
    page.voice.hear('对');
    expect(logged()).toEqual([['press', 0, 60, 8]]);
  });

  it('takes a better answer to its question, keeping the rest of it', () => {
    page.voice.hear('90公斤8个');
    page.voice.hear('不对，是7个');
    expect(logged()).toEqual([['press', 0, 90, 7]]);
  });

  it('does not log the same set twice in a row without asking', () => {
    page.voice.hear('60公斤8个');
    page.voice.hear('60公斤8个');
    expect(done().length).toBe(1);
    later();
    page.voice.hear('60公斤7个');
    expect(done()).toEqual([[60, 8], [60, 7]]);
  });

  it('corrects the last set, and undo puts it back', () => {
    page.voice.hear('60公斤8个');
    page.voice.hear('上一组是7个');
    expect(done()).toEqual([[60, 7]]);
    page.voice.tap('undo');
    expect(done()).toEqual([[60, 8]]);
  });

  it('undoes the set just logged', () => {
    page.voice.hear('60公斤8个');
    page.voice.hear('撤销');
    expect(training.deleteSet).toHaveBeenCalledWith('press', 0, jasmine.any(String));
    expect(done()).toEqual([]);
    expect(page.resting).toBeFalse();
  });

  it('logs to the next exercise while resting after the last set of one', () => {
    for (let i = 0; i < 3; i++) {
      page.voice.hear('60公斤8个');
      later();
    }
    expect(page.current!.id).toBe('press');
    page.voice.hear('40公斤10个');
    expect(logged()[3]).toEqual(['row', 0, 40, 10]);
  });

  it('offers to log the set before going to the next exercise', () => {
    page.voice.hear('60公斤8个，下一个动作');
    expect(logged()).toEqual([]);
    page.voice.tap('yes');
    expect(logged()).toEqual([['press', 0, 60, 8]]);
    expect(page.current!.id).toBe('row');
    expect(page.resting).toBeFalse();
  });

  it('changes the next set without logging anything', () => {
    page.voice.hear('太重了');
    expect(page.weight).toBe(57.5);
    page.voice.hear('加5公斤');
    expect(page.weight).toBe(62.5);
    expect(logged()).toEqual([]);
  });

  it('keeps pain with the last set and offers exercises that spare the joint', () => {
    page.voice.hear('60公斤8个');
    page.endRest();
    page.voice.start();
    page.voice.hear('疼');
    expect(says()).toBe('哪里疼？');
    page.voice.hear('膝盖');
    expect(training.logSet.calls.mostRecent().args[2].feel).toBe('pain:knee');
    expect(training.alternatives).toHaveBeenCalledWith('press', 'knee');
  });

  it('says to stop for a warning sign, and keeps saying it', () => {
    page.voice.hear('胸口疼');
    expect(page.voice.reply()?.tone).toBe('warn');
    expect(says()).toContain('急救');
    expect(coach.send).not.toHaveBeenCalled();
  });

  it('sends questions to the coach with where the user is, and nothing else', () => {
    coach.send.and.returnValue(of({ id: 1, sender: 'coach', text: '肩胛收紧。', suggestions: [], actions: [], createdAt: '' }));
    page.voice.hear('音乐大声一点');
    expect(coach.send).not.toHaveBeenCalled();
    page.voice.hear('卧推怎么保护肩膀');
    expect(coach.send).toHaveBeenCalledOnceWith('（正在训练：卧推，第 1/3 组）卧推怎么保护肩膀');
    expect(says()).toBe('肩胛收紧。');
  });

  it('logs nothing and says so when the server cannot be reached', () => {
    training.logSet.and.returnValue(throwError(() => new HttpErrorResponse({ status: 0 })));
    page.voice.hear('60公斤8个');
    expect(done()).toEqual([]);
    expect(page.voice.open()).toBeFalse();
  });

  it('listens only after the box is ticked', async () => {
    const f = TestBed.createComponent(VoiceCardComponent);
    const heard: string[] = [];
    f.componentInstance.heard.subscribe(t => heard.push(t));
    f.detectChanges();
    const el: HTMLElement = f.nativeElement;
    expect(f.componentInstance.state()).toBe('consent');
    expect(el.querySelector<HTMLInputElement>('input')!.checked).toBeFalse();
    expect(el.querySelector<HTMLButtonElement>('.wide')!.disabled).toBeTrue();
    f.componentInstance.agree();
    expect(f.componentInstance.state()).toBe('consent');

    el.querySelector<HTMLInputElement>('input')!.click();
    f.detectChanges();
    el.querySelector<HTMLButtonElement>('.wide')!.click();
    expect(f.componentInstance.state()).toBe('listening');
    FakeSpeech.last.say('60公斤8个');
    await f.whenStable();
    expect(heard).toEqual(['60公斤8个']);
    f.destroy();
  });

  it('keeps a question and its buttons while it listens for the answer', () => {
    localStorage.setItem('voice_agreed', '1');
    const f = TestBed.createComponent(VoiceCardComponent);
    const tapped: string[] = [];
    f.componentInstance.act.subscribe(id => tapped.push(id));
    f.componentRef.setInput('reply', { text: '16 公斤 8 个，对吗？', actions: [{ id: 'yes', label: '对', primary: true }] });
    f.detectChanges();
    f.componentInstance.listen(true);
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('对吗');
    f.nativeElement.querySelector('.acts .main').click();
    expect(tapped).toEqual(['yes']);
    expect(f.componentInstance.state()).toBe('reply');
    f.destroy();
  });

  it('explains a refused microphone', async () => {
    localStorage.setItem('voice_agreed', '1');
    const f = TestBed.createComponent(VoiceCardComponent);
    f.detectChanges();
    FakeSpeech.last.onerror?.({ error: 'not-allowed' });
    FakeSpeech.last.onend?.();
    await f.whenStable();
    expect(f.componentInstance.error()).toBe('denied');
    f.destroy();
  });
});
