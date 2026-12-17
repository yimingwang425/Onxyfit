import { TestBed } from '@angular/core/testing';
import { I18n } from '../i18n/i18n.service';
import { TrainingExercise } from '../services/training.service';
import { TrainingText } from './training-text';

function exercise(overrides: Partial<TrainingExercise> = {}): TrainingExercise {
  return {
    id: 'bench_press',
    name: { en: 'Barbell Bench Press', zh: '杠铃卧推' },
    cues: { en: 'Feet down', zh: '脚踩实' },
    pattern: 'h_push',
    role: 'MAIN',
    load: 'weight',
    perHand: false,
    perSide: false,
    sets: 3,
    low: 6,
    high: 10,
    restSeconds: 150,
    step: 2.5,
    weightKg: 61.235,
    reps: 7,
    seconds: null,
    reason: 'add_reps',
    params: { weightKg: 61.235, reps: [6, 6, 6] },
    settings: {},
    levelUp: null,
    done: [],
    planned: true,
    ...overrides,
  };
}

describe('TrainingText', () => {
  let text: TrainingText;
  let i18n: I18n;

  beforeEach(() => {
    TestBed.configureTestingModule({});
    i18n = TestBed.inject(I18n);
    text = TestBed.inject(TrainingText);
    i18n.lang.set('en');
  });

  it('words the plan, the target and last time in kilograms', () => {
    const e = exercise({ weightKg: 60, params: { weightKg: 60, reps: [6, 6, 6] } });
    expect(text.plan(e, 'kg')).toBe('3 × 6–10 reps · 60 kg');
    expect(text.target(e, 'kg')).toBe('60 kg × 7');
    expect(text.last(e, 'kg')).toBe('60 kg × 6, 6, 6');
  });

  it('shows pounds on the plate grid the load was made on', () => {
    expect(text.target(exercise(), 'lb')).toBe('135 lb × 7');
  });

  it('says when a big dumbbell jump has to be earned first', () => {
    const e = exercise({ params: { weightKg: 14, reps: [12, 12], next: 16 } });
    expect(text.reason(e, 'kg')).toBe('One more rep first, then up to 16 kg.');
  });

  it('follows the app language, names included', () => {
    i18n.lang.set('zh');
    const e = exercise({ load: 'time', weightKg: null, reps: null, seconds: 30, low: 20, high: 60, sets: 2, reason: 'add_time', params: { seconds: [25, 25] } });
    expect(text.name(e.name)).toBe('杠铃卧推');
    expect(text.plan(e, 'kg')).toBe('2 × 20–60 秒');
    expect(text.target(e, 'kg')).toBe('30 秒');
    expect(text.reason(e, 'kg')).toBe('比上次多坚持 5 秒。');
  });

  it('says why a load is held for pain or too little food, in both languages', () => {
    i18n.lang.set('zh');
    expect(text.reason(exercise({ reason: 'pain_hold' }), 'kg')).toContain('疼');
    expect(text.reason(exercise({ reason: 'fuel_hold' }), 'kg')).toContain('吃得偏少');
    i18n.lang.set('en');
    expect(text.reason(exercise({ reason: 'fuel_hold' }), 'kg')).toContain('eaten little');
    expect(text.list({ en: ['a', 'b'], zh: ['甲'] })).toEqual(['a', 'b']);
  });
});
