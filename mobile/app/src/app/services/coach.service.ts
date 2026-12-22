import { Injectable } from '@angular/core';
import { HttpClient, HttpResponse } from '@angular/common/http';
import { Observable, map } from 'rxjs';
import { environment } from '../../environments/environment';
import { AIPlan } from './plan.service';
import { localDateString } from './progress.service';

export interface CoachMeal {
  name: string;
  calories: number;
  macros?: { p: number; c: number; f: number };
  ingredients?: string[];
  recipe?: string[];
}

/**
 * A change the coach made or proposes. Check-ins and notes are APPLIED at once and can be undone
 * for a day; meal swaps, training and preference changes are PENDING until confirmed.
 */
export interface CoachAction {
  id: number;
  tool: string;
  status: 'APPLIED' | 'UNDONE' | 'PENDING' | 'CONFIRMED' | 'DECLINED' | 'EXPIRED' | 'FAILED';
  title: string;
  lines: string[];
  meal?: CoachMeal | null;
  confirmable: boolean;
  undoable: boolean;
  traceId?: string | null;
}

export type CoachKind = 'answer' | 'general' | 'clarify' | 'decline' | 'medical' | 'unavailable' | 'limit' | 'pro_required';

export interface CoachMessage {
  /** Null for replies the server did not keep (a limit reached, an empty message). */
  id: number | null;
  sender: 'user' | 'coach';
  text: string;
  kind?: CoachKind | null;
  suggestions: string[];
  page?: string | null;
  actions: CoachAction[];
  traceId?: string | null;
  createdAt: string;
}

export interface CoachActionResult {
  ok: boolean;
  text: string;
  action?: CoachAction | null;
  /** The updated plan, after a confirmed change to it. */
  plan?: AIPlan | null;
}

export interface CoachNote {
  id: number;
  category: 'INJURY' | 'SCHEDULE' | 'PREFERENCE' | 'GOAL' | 'OTHER';
  text: string;
  createdAt: string;
  expiresAt?: string | null;
}

export interface CoachNudge {
  id: string;
  text: string;
  suggestions: string[];
}

/** Pages the coach can point to; each one's link text is 'coach.page.<key>'. */
export const COACH_PAGES: Record<string, { path: string }> = {
  home: { path: '/tabs/tab1' },
  meals: { path: '/tabs/tab2' },
  training: { path: '/tabs/tab3' },
  progress: { path: '/progress' },
  profile: { path: '/auth/user-profile-setup?from=settings' },
  notes: { path: '/coach/notes' },
  order: { path: '/order' },
};

@Injectable({
  providedIn: 'root'
})
export class CoachService {
  private readonly endpoint = `${environment.apiUrl}/coach`;

  constructor(private http: HttpClient) {}

  send(text: string): Observable<CoachMessage> {
    return this.http.post<CoachMessage>(`${this.endpoint}/message`, { text, localDate: localDateString() });
  }

  history(): Observable<CoachMessage[]> {
    return this.http.get<CoachMessage[]>(`${this.endpoint}/messages`);
  }

  confirm(actionId: number): Observable<CoachActionResult> {
    return this.http.post<CoachActionResult>(`${this.endpoint}/actions/${actionId}/confirm`, {});
  }

  /** Turn a proposal down. Nothing changes; the server counts it, to measure how good proposals are. */
  decline(actionId: number): Observable<CoachActionResult> {
    return this.http.post<CoachActionResult>(`${this.endpoint}/actions/${actionId}/decline`, {});
  }

  undo(actionId: number): Observable<CoachActionResult> {
    return this.http.post<CoachActionResult>(`${this.endpoint}/actions/${actionId}/undo`, {});
  }

  notes(): Observable<CoachNote[]> {
    return this.http.get<CoachNote[]>(`${this.endpoint}/notes`);
  }

  deleteNote(id: number): Observable<void> {
    return this.http.delete<void>(`${this.endpoint}/notes/${id}`);
  }

  /** Something worth raising today, or null. */
  nudge(): Observable<CoachNudge | null> {
    return this.http
      .get<CoachNudge>(`${this.endpoint}/nudge`, { params: { localDate: localDateString() }, observe: 'response' })
      .pipe(map((response: HttpResponse<CoachNudge>) => (response.status === 204 ? null : response.body)));
  }
}
