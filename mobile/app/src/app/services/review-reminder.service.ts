import { Injectable, signal } from '@angular/core';
import { HttpBackend, HttpClient } from '@angular/common/http';
import { Observable, firstValueFrom } from 'rxjs';
import { environment } from '../../environments/environment';
import { I18n } from '../i18n/i18n.service';
import { bookPhoneReminder, onPhone, phoneReminderAllowed, phoneReminderHour, reviewSeen, turnOffPhoneReminder, turnOnPhoneReminder } from '../review/phone-reminder';

interface EmailReminder {
  on: boolean;
  hour: number | null;
  zone: string | null;
  email: string | null;
}

/** How the user is told on Sundays that the review is ready: by the phone in the app, by email on the web. */
export type ReminderChannel = 'phone' | 'email';

export interface Reminder {
  channel: ReminderChannel | null;
  hour: number;
  email: string;
}

export const REMINDER_HOURS = [9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 20, 21];
const DEFAULT_HOUR = 10;

/**
 * The Sunday reminder. Off until the user turns it on, and on in one place at a time, so nobody is told
 * twice.
 */
@Injectable({ providedIn: 'root' })
export class ReviewReminderService {
  /** Null until read. */
  readonly state = signal<Reminder | null>(null);
  private readonly endpoint = `${environment.apiUrl}/review/reminder`;
  private readonly signedOut: HttpClient;

  constructor(private http: HttpClient, private i18n: I18n, backend: HttpBackend) {
    // the link in the email works for whoever holds it; an expired session must not get in its way
    this.signedOut = new HttpClient(backend);
  }

  async load(): Promise<void> {
    const e = await firstValueFrom(this.http.get<EmailReminder>(this.endpoint));
    if (onPhone() && phoneReminderHour() && !(await phoneReminderAllowed())) turnOffPhoneReminder();
    this.show(e);
    const here = this.zone();
    // moved to another time zone: Sunday morning moves along
    if (e.on && e.hour && e.zone !== here) this.show(await this.putEmail(e.hour));
  }

  /** @returns false when the phone does not let the app send notifications */
  async turnOn(channel: ReminderChannel, hour = this.state()?.hour ?? DEFAULT_HOUR): Promise<boolean> {
    if (channel === 'phone') {
      if (!(await turnOnPhoneReminder(hour))) return false;
      await this.book();
      this.show(await firstValueFrom(this.http.delete<EmailReminder>(this.endpoint)));
    } else {
      const e = await this.putEmail(hour);
      turnOffPhoneReminder();
      this.show(e);
    }
    return true;
  }

  async turnOff(): Promise<void> {
    turnOffPhoneReminder();
    this.show(await firstValueFrom(this.http.delete<EmailReminder>(this.endpoint)));
  }

  /** On opening the app, coming back to it, or changing its language. */
  async book(): Promise<void> {
    await bookPhoneReminder(this.i18n.t('rem.pushTitle'), this.i18n.t('rem.pushBody')).catch(() => undefined);
  }

  seen(weekStart: string): void {
    if (!phoneReminderHour()) return;
    reviewSeen(weekStart);
    void this.book();
  }

  turnOffByToken(token: string): Observable<void> {
    return this.signedOut.post<void>(`${this.endpoint}/off`, null, { params: { token } });
  }

  private putEmail(hour: number): Promise<EmailReminder> {
    return firstValueFrom(this.http.put<EmailReminder>(this.endpoint, { hour, zone: this.zone() }));
  }

  private show(e: EmailReminder) {
    const phone = onPhone() ? phoneReminderHour() : null;
    this.state.set({ channel: phone ? 'phone' : e.on ? 'email' : null, hour: phone ?? e.hour ?? DEFAULT_HOUR, email: e.email ?? '' });
  }

  private zone(): string {
    return Intl.DateTimeFormat().resolvedOptions().timeZone || 'UTC';
  }
}
