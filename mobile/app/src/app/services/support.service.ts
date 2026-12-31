import { Injectable, signal } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Capacitor } from '@capacitor/core';
import { Observable, map, tap } from 'rxjs';
import { environment } from '../../environments/environment';
import { APP_VERSION } from '../version';
import { I18n } from '../i18n/i18n.service';

export interface SupportMessage {
  id: number;
  staff: boolean;
  text: string;
  at: string;
}
export interface Conversation {
  messages: SupportMessage[];
  closed: boolean;
}

/** The newest message's id: ids only grow, so of two answers from the server the higher is the later. */
export function lastId(messages: SupportMessage[]): number {
  return messages.length ? messages[messages.length - 1].id : 0;
}

/** The longest message the server takes, and how often an open conversation asks for news. */
export const SUPPORT_MAX_LENGTH = 1000;
export const POLL_MS = 5000;

/** The user's side of customer support. */
@Injectable({ providedIn: 'root' })
export class SupportService {
  private readonly endpoint = `${environment.apiUrl}/support`;
  /** Replies the user has not seen, for the badge on Me. */
  readonly unread = signal(0);

  constructor(private http: HttpClient, private i18n: I18n) {}

  refreshUnread(): Observable<number> {
    return this.http.get<{ unread: number }>(`${this.endpoint}/unread`).pipe(
      map(r => r.unread ?? 0),
      tap(n => this.unread.set(n))
    );
  }

  /** Reading marks the replies as seen. */
  read(): Observable<Conversation> {
    return this.http.get<Conversation>(this.endpoint).pipe(tap(() => this.unread.set(0)));
  }

  write(text: string): Observable<Conversation> {
    const client = [this.i18n.lang(), APP_VERSION, Capacitor.getPlatform()].join(' · ');
    return this.http.post<Conversation>(this.endpoint, { text, client });
  }
}
