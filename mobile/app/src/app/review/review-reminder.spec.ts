import { TestBed, fakeAsync, tick } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { HttpTestingController } from '@angular/common/http/testing';
import { Capacitor } from '@capacitor/core';
import { I18n } from '../i18n/i18n.service';
import { nextReminder, phone, turnOffPhoneReminder } from './phone-reminder';
import { ReminderOffPage } from './reminder-off.page';
import { ReviewReminderComponent } from './review-reminder.component';
import { ReviewReminderService } from '../services/review-reminder.service';

const zone = Intl.DateTimeFormat().resolvedOptions().timeZone;
const OFF = { on: false, hour: null, zone: null, email: 'a@example.com' };
const ON = { on: true, hour: 18, zone, email: 'a@example.com' };

describe('Sunday reminder', () => {
  beforeEach(() => TestBed.inject(I18n).set('en'));
  afterEach(() => {
    turnOffPhoneReminder();
    localStorage.removeItem('lang');
  });

  it('is booked for the coming Sunday at the hour, unless that has passed or the review was read', () => {
    const at = (now: string, seen: string | null = null) => {
      const d = nextReminder(new Date(now), 10, seen);
      return [d.getFullYear(), d.getMonth() + 1, d.getDate(), d.getHours(), d.getDay()].join('-');
    };
    expect(at('2026-12-23T08:00')).toBe('2026-12-27-10-0');
    expect(at('2026-12-27T09:59')).toBe('2026-12-27-10-0');
    expect(at('2026-12-27T10:00')).toBe('2027-1-3-10-0');
    expect(at('2026-12-27T08:00', '2026-12-27')).toBe('2027-1-3-10-0');
    expect(at('2026-12-30T08:00', '2026-12-27')).toBe('2027-1-3-10-0');
  });

  function open(first: object) {
    const fixture = TestBed.createComponent(ReviewReminderComponent);
    const http = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
    http.expectOne({ method: 'GET' }).flush(first);
    tick();
    fixture.detectChanges();
    return { fixture, http, el: fixture.nativeElement as HTMLElement };
  }
  const flip = (el: HTMLElement) => (el.querySelector('.switch') as HTMLButtonElement).click();

  it('is off until the user turns it on; on the web that means an email', fakeAsync(() => {
    const { fixture, http, el } = open(OFF);
    expect(el.querySelector('.switch')!.getAttribute('aria-checked')).toBe('false');
    expect(el.querySelector('select')).toBeNull();
    flip(el);
    const put = http.expectOne({ method: 'PUT' });
    expect(put.request.body).toEqual({ hour: 10, zone });
    put.flush({ ...ON, hour: 10 });
    tick();
    fixture.detectChanges();
    expect(el.querySelector('.switch')!.getAttribute('aria-checked')).toBe('true');
    expect(el.textContent).toContain('a@example.com');
    flip(el);
    http.expectOne({ method: 'DELETE' }).flush(OFF);
    tick();
    fixture.detectChanges();
    expect(el.querySelector('.switch')!.getAttribute('aria-checked')).toBe('false');
  }));

  it('moves to another hour, and says so when that was not saved', fakeAsync(() => {
    const { fixture, http, el } = open(ON);
    const select = el.querySelector('select')!;
    expect(select.value).toBe('18');
    select.value = '20';
    select.dispatchEvent(new Event('change'));
    const put = http.expectOne({ method: 'PUT' });
    expect(put.request.body.hour).toBe(20);
    put.flush('', { status: 500, statusText: 'x' });
    tick();
    fixture.detectChanges();
    expect(el.querySelector('[role=alert]')).not.toBeNull();
  }));

  it('follows the user to another time zone', fakeAsync(() => {
    const { http } = open({ ...ON, zone: 'Pacific/Kiritimati' });
    const put = http.expectOne({ method: 'PUT' });
    expect(put.request.body).toEqual({ hour: 18, zone });
    put.flush(ON);
    tick();
  }));

  it('is a phone notification in the app, and only one of the two is on', fakeAsync(() => {
    spyOn(Capacitor, 'isNativePlatform').and.returnValue(true);
    const reminders = TestBed.inject(ReviewReminderService);
    const http = TestBed.inject(HttpTestingController);
    localStorage.setItem('review_reminder_hour', '9');
    void reminders.turnOn('email', 9);
    http.expectOne({ method: 'PUT' }).flush({ ...ON, hour: 9 });
    tick();
    expect(reminders.state()).toEqual({ channel: 'email', hour: 9, email: 'a@example.com' });
    expect(localStorage.getItem('review_reminder_hour')).toBeNull();
  }));

  it('books one phone notification, moves it on once the review is read, and drops it on signing out', async () => {
    spyOn(Capacitor, 'isNativePlatform').and.returnValue(true);
    const real = phone.notifications;
    const booked: { id: number; body: string; schedule?: { at?: Date }; extra?: { path: string } }[] = [];
    let allowed = false;
    let cancelled = 0;
    phone.notifications = {
      requestPermissions: async () => ({ display: allowed ? 'granted' : 'denied' }),
      checkPermissions: async () => ({ display: allowed ? 'granted' : 'denied' }),
      schedule: async (o: { notifications: unknown[] }) => (booked.push(o.notifications[0] as (typeof booked)[0]), { notifications: [] }),
      cancel: async () => void cancelled++,
    } as unknown as typeof phone.notifications;
    try {
      const reminders = TestBed.inject(ReviewReminderService);
      const http = TestBed.inject(HttpTestingController);
      expect(await reminders.turnOn('phone', 10)).toBeFalse();
      expect(booked.length).toBe(0);
      allowed = true;
      const on = reminders.turnOn('phone', 10);
      await new Promise(r => setTimeout(r));
      http.expectOne({ method: 'DELETE' }).flush(OFF); // no email as well
      expect(await on).toBeTrue();
      expect(reminders.state()!.channel).toBe('phone');
      const first = booked[0].schedule!.at!;
      expect([first.getDay(), first.getHours()]).toEqual([0, 10]);
      expect(booked[0].extra).toEqual({ path: '/review' });
      expect(booked[0].body).toContain('pick one thing');

      const sunday = `${first.getFullYear()}-${String(first.getMonth() + 1).padStart(2, '0')}-${String(first.getDate()).padStart(2, '0')}`;
      reminders.seen(sunday);
      await new Promise(r => setTimeout(r));
      expect(Math.round((booked[1].schedule!.at!.getTime() - first.getTime()) / 864e5)).toBe(7);
      expect(booked[1].id).toBe(booked[0].id);

      turnOffPhoneReminder();
      expect(cancelled).toBe(1);
      await reminders.book();
      expect(booked.length).toBe(2);
    } finally {
      phone.notifications = real;
    }
  });
});

describe('Sunday email, turned off from the email', () => {
  it('takes a tap, not just opening the link', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([]), { provide: ActivatedRoute, useValue: { snapshot: { paramMap: convertToParamMap({ token: 'abc' }) } } }] });
    TestBed.inject(I18n).set('en');
    const fixture = TestBed.createComponent(ReminderOffPage);
    const http = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
    http.expectNone(() => true);
    fixture.nativeElement.querySelector('button').click();
    const post = http.expectOne(r => r.url.endsWith('/review/reminder/off'));
    expect(post.request.params.get('token')).toBe('abc');
    post.flush(null);
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Sunday emails are off');
  });
});
