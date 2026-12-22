import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { CanActivate, Router, UrlTree } from '@angular/router';
import { Observable, catchError, map, of } from 'rxjs';
import { environment } from '../../environments/environment';
import { AuthService } from './auth';
import { SupportMessage } from './support.service';

export interface Overview {
  users: number;
  newUsers: number;
  withPlan: number;
  active: number;
  trials: number;
  paid: number;
  waiting: number;
}
export interface InboxItem {
  id: number;
  login: string;
  preview: string;
  lastMessageAt: string;
  unread: number;
  waiting: boolean;
  closed: boolean;
  online: boolean;
}
export interface SupportDetail {
  thread: InboxItem;
  messages: SupportMessage[];
  client: string | null;
  joinedAt: string | null;
  subscription: string | null;
  hasProfile: boolean;
}

export function isAdmin(account: { authorities?: string[] } | null | undefined): boolean {
  return !!account?.authorities?.includes('ROLE_ADMIN');
}

/** The admin console. The server refuses anyone who is not an administrator; the app only hides the way in. */
@Injectable({ providedIn: 'root' })
export class AdminService {
  private readonly endpoint = `${environment.apiUrl}/admin`;

  constructor(private http: HttpClient) {}

  overview(): Observable<Overview> {
    return this.http.get<Overview>(`${this.endpoint}/overview`);
  }

  aiQuality(): Observable<any> {
    return this.http.get(`${this.endpoint}/ai-quality`);
  }

  inbox(closed: boolean): Observable<InboxItem[]> {
    return this.http.get<InboxItem[]>(`${this.endpoint}/support`, { params: { closed } });
  }

  open(id: number): Observable<SupportDetail> {
    return this.http.get<SupportDetail>(`${this.endpoint}/support/${id}`);
  }

  reply(id: number, text: string): Observable<SupportDetail> {
    return this.http.post<SupportDetail>(`${this.endpoint}/support/${id}/reply`, { text });
  }

  setClosed(id: number, closed: boolean): Observable<SupportDetail> {
    return this.http.put<SupportDetail>(`${this.endpoint}/support/${id}`, { closed });
  }
}

@Injectable({ providedIn: 'root' })
export class AdminGuard implements CanActivate {
  constructor(private auth: AuthService, private router: Router) {}

  canActivate(): Observable<boolean | UrlTree> {
    const away = this.router.parseUrl('/tabs/tab4');
    return this.auth.identity().pipe(
      map(account => isAdmin(account) || away),
      catchError(() => of(away))
    );
  }
}
