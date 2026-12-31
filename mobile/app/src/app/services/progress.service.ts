import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';

/** One day of tracking, as stored on the server. */
export interface CheckIn {
  id?: number;
  /** yyyy-MM-dd */
  logDate: string;
  weightKg?: number | null;
  /** Waist at the navel, cm. */
  waistCm?: number | null;
  completedWorkout: boolean;
  mood?: Mood | null;
  /** The mood was logged after the day's workout was already done, so it says nothing about readiness. */
  moodAfterWorkout?: boolean | null;
}

/** The weight trend and measured maintenance the server reads from the scale and the food log. */
export interface BodyTrend {
  /** Every day from the first weigh-in shown: the scale reading if any, and the trend. */
  points: { date: string; weightKg: number | null; trendKg: number }[];
  trendKg: number | null;
  weeklyChangeKg: number | null;
  trendReady: boolean;
  /** Null until certain enough to show. */
  expenditureKcal: number | null;
  expenditureSdKcal: number | null;
  /** Read from what was eaten; otherwise from the plan's targets. */
  expenditureFromFood: boolean;
  formulaKcal: number | null;
  weighInsNeeded: number;
  loggedDays: number;
  loggedAvgKcal: number | null;
  targetAvgKcal: number | null;
  waist: { date: string; cm: number }[];
  waistChangeCm: number | null;
  /** The measured maintenance is Pro and this account is on the free plan: it is left out. */
  insightLocked?: boolean;
  /** What each plan so far started from, oldest first: the estimate and how unsure it was. */
  learning?: { from: string; maintenanceKcal: number; sdKcal: number; targetKcal: number }[];
  /** Weight moves slowly and only some food logging can say why. */
  foodLogWouldTell?: boolean;
}

export type Mood = 'Energetic' | 'Neutral' | 'Tired' | 'Stressed';

/** Moods that call for taking it easier. */
export function isRunDown(mood: string | null | undefined): boolean {
  return mood === 'Tired' || mood === 'Stressed';
}

/** A date as yyyy-MM-dd in the device's own time zone (toISOString would give the UTC day). */
export function localDateString(date: Date = new Date()): string {
  const month = String(date.getMonth() + 1).padStart(2, '0');
  const day = String(date.getDate()).padStart(2, '0');
  return `${date.getFullYear()}-${month}-${day}`;
}

/**
 * Daily check-ins: body weight, whether the day's workout was done, and mood. The server uses them
 * each week to adjust the next plan.
 */
@Injectable({
  providedIn: 'root'
})
export class ProgressService {
  private readonly endpoint = `${environment.apiUrl}/progress-logs`;

  constructor(private http: HttpClient) {}

  /** Record today's weight, workout and/or mood; whatever is left out keeps its stored value. */
  checkIn(data: { weightKg?: number; waistCm?: number; completedWorkout?: boolean; mood?: Mood }): Observable<CheckIn> {
    return this.http.put<CheckIn>(`${this.endpoint}/today`, { ...data, logDate: localDateString() });
  }

  /** The weight trend, measured maintenance and waist. */
  trend(): Observable<BodyTrend> {
    return this.http.get<BodyTrend>(`${this.endpoint}/trend`, { params: { today: localDateString() } });
  }

  /** Check-ins of the last `days` days, oldest first. */
  recent(days = 28): Observable<CheckIn[]> {
    return this.http.get<CheckIn[]>(`${this.endpoint}/recent`, { params: { days } });
  }
}
