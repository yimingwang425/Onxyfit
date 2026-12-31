import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import { localDateString } from './progress.service';

export type FocusKind = 'sessions' | 'protein' | 'eat_enough' | 'on_target' | 'weekend' | 'log_food' | 'weigh' | 'waist';

export interface Focus {
  kind: FocusKind;
  target: number;
}

export interface FocusResult extends Focus {
  done: number;
}

/** Something the logs show; the app puts the code into words (review-text.ts). */
export interface Finding {
  code: string;
  good: boolean;
  params: Record<string, number>;
}

/** A week in numbers; the averages are null when too little food was logged. */
export interface WeekNumbers {
  planned: number;
  trained: number;
  foodDays: number;
  avgKcal: number | null;
  avgTargetKcal: number | null;
  avgProteinG: number | null;
  avgTargetProteinG: number | null;
  weighIns: number;
}

export interface WeekResult {
  from: string;
  to: string;
  verdict: 'early' | 'unsure' | 'working' | 'recomp' | 'fast' | 'stalled' | 'away' | 'steady' | 'drifting';
  /** Why it isn't working; 'locked' when that is part of Pro. */
  cause: 'ate_over' | 'ate_under' | 'plan_off' | 'unlogged' | 'locked' | null;
  weeklyChangeKg: number | null;
  weighInsNeeded: number;
  week: WeekNumbers;
  before: WeekNumbers | null;
  findings: Finding[];
  /** What to work on this week, the engine's pick first. */
  options: Focus[];
  /** How last week's focus went. */
  last: FocusResult | null;
}

export interface ReviewView {
  available: boolean;
  weekStart: string;
  review: WeekResult | null;
  days: { date: string; planned: boolean; trained: boolean; food: boolean; weighed: boolean }[];
  plan: { kcalBefore: number; kcalNow: number; sessionsBefore: number; sessionsNow: number; reasons: string[] } | null;
  /** This week's focus and how far it is. */
  focus: FocusResult | null;
  /** A note of the coach's that explains one of the findings, as picked by the model. */
  link: { code: string; note: string } | null;
  /** The model can be asked for one. */
  linkOpen: boolean;
}

/** The weekly review: how last week went, and the one thing to work on this week. */
@Injectable({ providedIn: 'root' })
export class ReviewService {
  private readonly endpoint = `${environment.apiUrl}/review`;

  constructor(private http: HttpClient) {}

  get(): Observable<ReviewView> {
    return this.http.get<ReviewView>(this.endpoint, { params: { date: localDateString() } });
  }

  /** Work on one of the options this week, or on nothing (null). */
  choose(kind: FocusKind | null): Observable<ReviewView> {
    return this.http.put<ReviewView>(`${this.endpoint}/focus`, { localDate: localDateString(), kind });
  }

  /** Have the model look for a note that explains a finding. */
  findLink(): Observable<ReviewView> {
    return this.http.post<ReviewView>(`${this.endpoint}/link`, { localDate: localDateString() });
  }
}
