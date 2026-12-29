import { Injectable, signal } from '@angular/core';
import { HttpClient, HttpResponse } from '@angular/common/http';
import { Observable, map, tap } from 'rxjs';
import { environment } from '../../environments/environment';
import type { CharacterId } from '../squad/rig';
import type { Step } from '../squad/stage';

export type PartnerId = Exclude<CharacterId, 'coach'>;
export const PARTNER_IDS: PartnerId[] = ['juno', 'milo', 'kai', 'rhea', 'noa'];
export const MAX_PARTNERS = 2;
export const SQUAD_MAX_TEXT = 300;

export interface SquadPayload {
  /** What the picture shows, in Chinese: for screen readers when the app is in Chinese. */
  stage?: string;
  steps?: Step[];
  /** The picture is still being made. */
  drawing?: boolean;
  options?: string[];
  chosen?: string;
  board?: string;
  bet?: { on: string; forfeit: string };
  danger?: 'self_harm' | 'eating' | 'urgent';
}
export interface SquadMessage {
  id: number;
  who: CharacterId | 'user' | 'app';
  kind: string;
  text: string;
  payload: SquadPayload;
  /** A message of the user's that the squad has read. */
  read: boolean;
  at: string;
}
export interface SquadThread {
  id: string;
  last: SquadMessage | null;
  unread: number;
  typing: boolean;
}
export interface Squad {
  partners: PartnerId[];
  muted: string[];
  trainHour: number | null;
  proactive: boolean;
  quietToday: boolean;
  threads: SquadThread[];
  left: number;
}
export interface SquadChat {
  messages: SquadMessage[];
  typing: boolean;
  /** The squad could not be reached and the user's last message is still unread. */
  stuck: boolean;
  left: number;
}
/** What is left out stays as it is. trainHour: -1 for no fixed time. */
export interface SquadChange {
  partners?: PartnerId[];
  muted?: string[];
  trainHour?: number;
  proactive?: boolean;
  quietToday?: boolean;
  zone?: string;
}

/** The training squad: who is in it, and its chats. The partners answer in their own time, so an open chat keeps asking. */
@Injectable({ providedIn: 'root' })
export class SquadService {
  private readonly endpoint = `${environment.apiUrl}/squad`;
  /** Messages the user has not seen, for the badge on the tab. */
  readonly unread = signal(0);

  constructor(private http: HttpClient) {}

  /** The squad, or null when there is none yet. */
  load(): Observable<Squad | null> {
    return this.http.get<Squad>(this.endpoint, { observe: 'response' }).pipe(
      map((r: HttpResponse<Squad>) => r.body),
      tap(s => this.unread.set(s?.threads.reduce((n, t) => n + t.unread, 0) ?? 0))
    );
  }

  refreshUnread(): Observable<number> {
    return this.http.get<{ unread: number }>(`${this.endpoint}/unread`).pipe(
      map(r => r.unread ?? 0),
      tap(n => this.unread.set(n))
    );
  }

  create(change: SquadChange): Observable<Squad> {
    return this.http.post<Squad>(this.endpoint, { ...change, zone: zone() });
  }

  update(change: SquadChange): Observable<Squad> {
    return this.http.put<Squad>(this.endpoint, { ...change, zone: zone() });
  }

  breakUp(): Observable<void> {
    return this.http.delete<void>(this.endpoint).pipe(tap(() => this.unread.set(0)));
  }

  read(thread: string): Observable<SquadChat> {
    return this.http.get<SquadChat>(`${this.endpoint}/threads/${thread}`);
  }

  /** @param reply the message whose option was tapped */
  write(thread: string, text: string, reply?: number): Observable<SquadChat> {
    return this.http.post<SquadChat>(`${this.endpoint}/threads/${thread}`, { text, reply });
  }

  retry(thread: string): Observable<SquadChat> {
    return this.http.post<SquadChat>(`${this.endpoint}/threads/${thread}/retry`, {});
  }

  clear(thread: string): Observable<SquadChat> {
    return this.http.delete<SquadChat>(`${this.endpoint}/threads/${thread}`);
  }

  /** Training is done: whether the squad has something to say about it. */
  after(): Observable<boolean> {
    return this.http.post<{ talking: boolean }>(`${this.endpoint}/after`, {}).pipe(map(r => r.talking));
  }
}

function zone(): string {
  return Intl.DateTimeFormat().resolvedOptions().timeZone;
}
