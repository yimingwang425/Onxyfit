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
  /** Something the partner adds to the thing of theirs that grows; options are the user's verdict. */
  keep?: string;
  /** The user bumped fists over it. */
  fist?: boolean;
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
  /** How much the partner has added to the thing of theirs. */
  kept: number;
}
/** A squad there was. id: the thread its group chat is kept under, to be read only. */
export interface PastSquad {
  id: string;
  partners: PartnerId[];
  from: string;
  to: string;
  sessions: number;
}
export interface Kept {
  id: number;
  text: string;
  chosen: string | null;
  options: string[];
  at: string;
}
export interface Squad {
  /** None when there is no squad now, only what is left of earlier ones. */
  partners: PartnerId[];
  muted: string[];
  trainHour: number | null;
  proactive: boolean;
  quietToday: boolean;
  threads: SquadThread[];
  left: number;
  createdAt?: string;
  /** Chats with partners who are in no squad any more. */
  former: SquadThread[];
  /** Newest first. */
  past: PastSquad[];
  /** When the user checked in at the gym today. */
  arrivedAt?: string | null;
}
export interface SquadChat {
  messages: SquadMessage[];
  typing: boolean;
  /** The squad could not be reached and the user's last message is still unread. */
  stuck: boolean;
  left: number;
  /** There are older messages. */
  more: boolean;
}
/** What is left out stays as it is. trainHour: -1 for no fixed time. */
export interface SquadChange {
  muted?: string[];
  trainHour?: number;
  proactive?: boolean;
  quietToday?: boolean;
  zone?: string;
}

/** What the rest of the app shows of the squad. note: the newest message since checking in that has not been seen. */
export interface SquadBadge {
  unread: number;
  squad: boolean;
  arrivedAt: string | null;
  note: { thread: string; message: SquadMessage } | null;
}
/** After checking in, whether somebody wrote is asked this often, this many times. They may well not write. */
const LISTEN_MS = 4000;
const LISTEN_TIMES = 20;

/** The training squad: who is in it, and its chats. The partners answer in their own time, so an open chat keeps asking. */
@Injectable({ providedIn: 'root' })
export class SquadService {
  private readonly endpoint = `${environment.apiUrl}/squad`;
  /** Messages the user has not seen, for the badge on the tab. */
  readonly unread = signal(0);
  readonly badge = signal<SquadBadge | null>(null);
  private listening?: ReturnType<typeof setInterval>;

  constructor(private http: HttpClient) {}

  /** The squad, or null when there is none yet. */
  load(): Observable<Squad | null> {
    return this.http.get<Squad>(this.endpoint, { observe: 'response' }).pipe(
      map((r: HttpResponse<Squad>) => r.body),
      tap(s =>
        this.show({ unread: [...(s?.threads ?? []), ...(s?.former ?? [])].reduce((n, t) => n + t.unread, 0), squad: !!s?.partners.length, arrivedAt: s?.arrivedAt ?? null, note: this.badge()?.note ?? null })
      )
    );
  }

  refreshUnread(): Observable<number> {
    return this.http.get<SquadBadge>(`${this.endpoint}/unread`).pipe(
      tap(b => this.show(b)),
      map(b => b.unread ?? 0)
    );
  }

  /** The user is at the gym. The partners decide for themselves whether to write, so nothing here waits for them. */
  arrived(): Observable<SquadBadge> {
    return this.http.post<SquadBadge>(`${this.endpoint}/arrived`, {}).pipe(
      tap(b => {
        this.show(b);
        this.listen();
      })
    );
  }

  private show(b: SquadBadge) {
    this.badge.set(b);
    this.unread.set(b.unread ?? 0);
  }

  private listen() {
    clearInterval(this.listening);
    let left = LISTEN_TIMES;
    this.listening = setInterval(() => {
      if (--left <= 0) clearInterval(this.listening);
      if (!document.hidden) this.refreshUnread().subscribe({ error: () => undefined });
    }, LISTEN_MS);
  }

  /** Forms the squad. Who is in it stays: for others, it is disbanded and another one formed. */
  create(change: SquadChange & { partners: PartnerId[] }): Observable<Squad> {
    return this.http.post<Squad>(this.endpoint, { ...change, zone: zone() });
  }

  update(change: SquadChange): Observable<Squad> {
    return this.http.put<Squad>(this.endpoint, { ...change, zone: zone() });
  }

  /** The group chat stays to be read, the private chats go on. */
  breakUp(): Observable<void> {
    return this.http.delete<void>(this.endpoint).pipe(tap(() => this.badge.set(null)));
  }

  /** Every chat, every squad there was, and what the partners remember. */
  deleteEverything(): Observable<void> {
    return this.http.delete<void>(`${this.endpoint}/everything`).pipe(
      tap(() => {
        this.unread.set(0);
        this.badge.set(null);
      })
    );
  }

  kept(partner: string): Observable<Kept[]> {
    return this.http.get<Kept[]>(`${this.endpoint}/kept/${partner}`);
  }

  /** @param before only what came before this message */
  read(thread: string, before?: number): Observable<SquadChat> {
    return this.http.get<SquadChat>(`${this.endpoint}/threads/${thread}${before ? `?before=${before}` : ''}`);
  }

  /** @param reply the message whose option was tapped */
  write(thread: string, text: string, reply?: number): Observable<SquadChat> {
    return this.http.post<SquadChat>(`${this.endpoint}/threads/${thread}`, { text, reply });
  }

  retry(thread: string): Observable<SquadChat> {
    return this.http.post<SquadChat>(`${this.endpoint}/threads/${thread}/retry`, {});
  }

  /** An answer without words, or taking it back. */
  bump(thread: string, id: number, on: boolean): Observable<SquadMessage> {
    const url = `${this.endpoint}/threads/${thread}/messages/${id}/fist`;
    return on ? this.http.put<SquadMessage>(url, {}) : this.http.delete<SquadMessage>(url);
  }

  clear(thread: string): Observable<void> {
    return this.http.delete<void>(`${this.endpoint}/threads/${thread}`);
  }

  /** Training is done: whether the squad has something to say about it. */
  after(): Observable<boolean> {
    return this.http.post<{ talking: boolean }>(`${this.endpoint}/after`, {}).pipe(map(r => r.talking));
  }
}

function zone(): string {
  return Intl.DateTimeFormat().resolvedOptions().timeZone;
}
