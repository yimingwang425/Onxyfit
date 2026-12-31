import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';

export type AiFeature = 'MEAL_PLAN' | 'MEAL_SWAP' | 'WEEK_CONSTRAINT' | 'PREFERENCES' | 'COACH_REPLY';

/** Why something got a thumbs down. The codes must match AiFeedbackService.REASONS on the server. */
export const DOWN_REASONS: { code: string; label: string }[] = [
  { code: 'TOO_COMPLEX', label: 'Too much cooking' },
  { code: 'DONT_LIKE', label: 'Not to my taste' },
  { code: 'WRONG_NUTRITION', label: 'Calories or protein look off' },
  { code: 'RESTRICTION', label: 'Has something I avoid' },
  { code: 'OTHER', label: 'Something else' },
];

export interface AiRating {
  feature: AiFeature;
  signal: 'UP' | 'DOWN';
  reason?: string | null;
  /** What was rated, e.g. the meal's name. */
  subject?: string | null;
  planId?: number | null;
  /** Where in the plan, e.g. "3:dinner". */
  ref?: string | null;
  traceId?: string | null;
}

/**
 * Sends the user's ratings of what the AI made. They are how the quality of meals, coach replies
 * and suggestions is measured once real people use them.
 */
@Injectable({ providedIn: 'root' })
export class AiFeedbackService {
  private readonly endpoint = `${environment.apiUrl}/ai-feedback`;

  constructor(private http: HttpClient) {}

  rate(rating: AiRating): Observable<void> {
    return this.http.post<void>(this.endpoint, rating);
  }
}
