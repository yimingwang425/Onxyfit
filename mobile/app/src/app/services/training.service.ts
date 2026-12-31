import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, map, of } from 'rxjs';
import { environment } from '../../environments/environment';
import { localDateString } from './progress.service';

/** Text in both languages, as the exercise library has it. */
export type Bilingual = { en: string; zh: string };

export type LoadKind = 'weight' | 'reps' | 'time';

export interface SetDone {
  setIndex: number;
  weightKg: number | null;
  reps: number | null;
  seconds: number | null;
  /** How the set felt, if the user said: 'target', 'elsewhere:<place>' or 'pain:<place>'. */
  feel?: string | null;
}

/** How to do an exercise well, as the guide library has it. */
export interface ExerciseGuide {
  setup: Bilingual;
  steps: { en: string[]; zh: string[] };
  mistakes: { id: string; en: string; zh: string; fix: Bilingual }[];
  target: string[];
  wrongFeel: { where: string; cause: Bilingual; fix: Bilingual }[];
  breathing: Bilingual;
  /** Seconds down, paused and up; null for a hold. */
  tempo: [number, number, number] | null;
  /** What is worth noting between sessions: seat, grip... */
  settings: string[];
}

/** Places a set can hurt. */
export const PAIN_PLACES = ['knee', 'lower_back', 'shoulder', 'wrist', 'elbow', 'neck', 'hip', 'other'] as const;

/** One exercise of a session with what to do today; loads always in kg, on the user's own grid. */
export interface TrainingExercise {
  id: string;
  name: Bilingual;
  cues: Bilingual;
  pattern: string;
  role: 'MAIN' | 'SECONDARY' | 'ACCESSORY';
  load: LoadKind;
  perHand: boolean;
  perSide: boolean;
  sets: number;
  low: number;
  high: number;
  restSeconds: number;
  /** The smallest real change of load, in the user's unit; null without a load. */
  step: number | null;
  weightKg: number | null;
  reps: number | null;
  seconds: number | null;
  /** Why the suggestion is what it is: start, calibrate, increase, add_reps, repeat, deload, hold, level_up, at_top, add_time, start_reps. */
  reason: string | null;
  params: Record<string, any>;
  levelUp: string | null;
  done: SetDone[];
  planned: boolean;
  /** How the user set it up last time: { seat: '4' }. */
  settings: Record<string, string>;
  /** Lighter sets before the work sets of the first heavy lift; never logged. */
  warmups?: { weightKg: number; reps: number }[];
}

/** Too little eaten lately to add weight today. */
export interface UnderFed {
  kind: 'kcal' | 'protein';
  eatenKcal: number | null;
  targetKcal: number | null;
  proteinPerKg: number | null;
}

export interface TrainingDay {
  date: string;
  day: number;
  session: string;
  training: boolean;
  recoveryWeek: boolean;
  minutes: number;
  unit: 'kg' | 'lb';
  completed: boolean;
  exercises: TrainingExercise[];
  /** planned, skipped (not training on a planned day) or extra (training on a rest day). */
  dayReason: 'planned' | 'skipped' | 'extra';
  /** How many more kcal a training day has than a rest day. */
  fuelKcal: number | null;
  underFed: UnderFed | null;
  /** How today was adjusted against the plan (less time, a joint spared, equipment taken), or null. */
  adjust: DayAdjust | null;
}

/** Today as it actually is, against the plan. */
export interface DayAdjust {
  minutes: number | null;
  avoid: string | null;
  unavailable: string[];
  plannedMinutes: number;
  removed: Bilingual[];
  added: Bilingual[];
}

export interface AdjustRequest {
  minutes?: number;
  avoid?: string;
  unavailable?: string[];
  clear?: boolean;
}

export interface TrainingWeekDay {
  date: string;
  day: number;
  session: string;
  training: boolean;
  minutes: number;
  exercises: Bilingual[];
  completed: boolean;
}

export interface TrainingSetup {
  configured: boolean;
  days: number;
  minutes: number;
  equipment: string[];
  experience: number;
  injuries: string[];
  unit: 'kg' | 'lb';
}

export interface TrainingWeek {
  start: string;
  sessions: number;
  completed: number;
  days: TrainingWeekDay[];
  setup: TrainingSetup;
}

export interface Alternative {
  id: string;
  name: Bilingual;
  equipment: string[];
  level: number;
  load: LoadKind;
  harder: boolean;
}

export interface TrainingSummary {
  date: string;
  exercises: number;
  sets: number;
  reps: number;
  volumeKg: number;
  records: { exerciseId: string; name: Bilingual; weightKg: number; reps: number; e1rmKg: number; previousE1rmKg: number | null }[];
  levelUps: { exerciseId: string; from: Bilingual; nextId: string; to: Bilingual }[];
  nextTime: { exerciseId: string; name: Bilingual; weightKg: number | null; reps: number | null; seconds: number | null; reason: string }[];
}

export interface LiftTrend {
  exerciseId: string;
  name: Bilingual;
  points: { date: string; e1rmKg: number }[];
  changePct: number;
}

export interface StrengthProgress {
  days: number;
  sessions: number;
  sets: number;
  unit: 'kg' | 'lb';
  lifts: LiftTrend[];
}

export const EQUIPMENT = ['dumbbells', 'bench', 'barbell', 'rack', 'kettlebell', 'pullup_bar', 'band', 'cable', 'machine'] as const;
export const JOINTS = ['knee', 'lower_back', 'shoulder', 'wrist', 'elbow'] as const;
/** A full gym, a home with dumbbells and a bench, or the floor: most people are one of these. */
export const EQUIPMENT_PRESETS: Record<'gym' | 'home' | 'none', string[]> = {
  gym: [...EQUIPMENT],
  home: ['dumbbells', 'bench', 'band', 'pullup_bar'],
  none: [],
};

const LB = 0.45359237;

/** A load for display: kg as it is, or pounds rounded to the plate grid it was made on. */
export function displayLoad(kg: number | null | undefined, unit: 'kg' | 'lb'): string {
  if (kg == null) return '';
  if (unit === 'lb') return String(Math.round(kg / LB));
  return String(Math.round(kg * 100) / 100);
}

/** What the user typed, back to kilograms. */
export function toKg(value: number, unit: 'kg' | 'lb'): number {
  return unit === 'lb' ? Math.round(value * LB * 1000) / 1000 : value;
}

@Injectable({ providedIn: 'root' })
export class TrainingService {
  private readonly endpoint = `${environment.apiUrl}/training`;

  constructor(private http: HttpClient) {}

  day(date = localDateString()): Observable<TrainingDay> {
    return this.http.get<TrainingDay>(`${this.endpoint}/day`, { params: { date } });
  }

  week(date = localDateString()): Observable<TrainingWeek> {
    return this.http.get<TrainingWeek>(`${this.endpoint}/week`, { params: { date } });
  }

  logSet(
    exerciseId: string,
    setIndex: number,
    done: { weightKg?: number | null; reps?: number | null; seconds?: number | null; feel?: string },
    date = localDateString()
  ) {
    return this.http.post<SetDone>(`${this.endpoint}/sets`, { localDate: date, exerciseId, setIndex, ...done });
  }

  deleteSet(exerciseId: string, setIndex: number, date = localDateString()) {
    return this.http.delete<void>(`${this.endpoint}/sets`, { params: { date, exerciseId, setIndex } });
  }

  finish(date = localDateString()): Observable<TrainingSummary> {
    return this.http.post<TrainingSummary>(`${this.endpoint}/finish`, { localDate: date });
  }

  /** @param avoid a joint to spare, after a set that hurt it */
  alternatives(exerciseId: string, avoid?: string): Observable<Alternative[]> {
    return this.http.get<Alternative[]>(`${this.endpoint}/alternatives`, { params: avoid ? { exerciseId, avoid } : { exerciseId } });
  }

  private guideCache = new Map<string, ExerciseGuide>();

  /** The guides of these exercises; each is fetched once. */
  guides(ids: string[]): Observable<Record<string, ExerciseGuide>> {
    const missing = ids.filter(id => !this.guideCache.has(id));
    const fromCache = () => {
      const out: Record<string, ExerciseGuide> = {};
      ids.forEach(id => {
        const g = this.guideCache.get(id);
        if (g) out[id] = g;
      });
      return out;
    };
    if (!missing.length) return of(fromCache());
    return this.http.get<Record<string, ExerciseGuide>>(`${this.endpoint}/guides`, { params: { ids: missing.join(',') } }).pipe(
      map(found => {
        Object.entries(found).forEach(([id, g]) => this.guideCache.set(id, g));
        return fromCache();
      })
    );
  }

  saveSettings(exerciseId: string, values: Record<string, string>): Observable<Record<string, string>> {
    return this.http.put<Record<string, string>>(`${this.endpoint}/settings/${exerciseId}`, values);
  }

  /** Not training today after all (true), or training again (false). */
  skip(skipped: boolean, date = localDateString()): Observable<TrainingDay> {
    return this.http.post<TrainingDay>(`${this.endpoint}/skip`, { localDate: date, skipped });
  }

  /** Adjust today's session (added to what was already adjusted), or clear to go back to the plan. */
  adjust(request: AdjustRequest, date = localDateString()): Observable<TrainingDay> {
    return this.http.post<TrainingDay>(`${this.endpoint}/adjust`, { localDate: date, ...request });
  }

  swap(from: string, to: string, date = localDateString()): Observable<TrainingDay> {
    return this.http.post<TrainingDay>(`${this.endpoint}/swap`, { localDate: date, from, to });
  }

  progress(days = 84, date = localDateString()): Observable<StrengthProgress> {
    return this.http.get<StrengthProgress>(`${this.endpoint}/progress`, { params: { date, days } });
  }

  setup(): Observable<TrainingSetup> {
    return this.http.get<TrainingSetup>(`${this.endpoint}/setup`);
  }

  saveSetup(setup: Partial<Omit<TrainingSetup, 'configured'>>): Observable<TrainingSetup> {
    return this.http.put<TrainingSetup>(`${this.endpoint}/setup`, setup);
  }
}
