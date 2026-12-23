import { Capacitor } from '@capacitor/core';
import { LocalNotifications } from '@capacitor/local-notifications';

/**
 * The Sunday reminder as a notification of the phone itself: the app books the next one and the phone
 * shows it, so no server knows. Only one is ever booked, and only while the app is being opened: whoever
 * stops using it hears from it once more and then not again.
 */
const HOUR_KEY = 'review_reminder_hour';
const SEEN_KEY = 'review_seen';
const ID = 7001;

/** The phone's own notifications, replaceable in tests. */
export const phone: { notifications: Pick<typeof LocalNotifications, 'requestPermissions' | 'checkPermissions' | 'schedule' | 'cancel' | 'addListener'> } = {
  notifications: LocalNotifications,
};

const dayKey = (d: Date) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;

/** The coming Sunday at the hour; the one after when that has gone by or its review was already read. */
export function nextReminder(now: Date, hour: number, seen: string | null): Date {
  const at = new Date(now.getFullYear(), now.getMonth(), now.getDate() + ((7 - now.getDay()) % 7), hour);
  if (at <= now || seen === dayKey(at)) at.setDate(at.getDate() + 7);
  return at;
}

export function onPhone(): boolean {
  return Capacitor.isNativePlatform();
}

export function phoneReminderHour(): number | null {
  const h = Number(localStorage.getItem(HOUR_KEY));
  return h || null;
}

/** Asks for permission the first time. False when the user has notifications off for the app. */
export async function turnOnPhoneReminder(hour: number): Promise<boolean> {
  const { display } = await phone.notifications.requestPermissions();
  if (display !== 'granted') return false;
  localStorage.setItem(HOUR_KEY, String(hour));
  return true;
}

/** Notifications can be switched off in the phone's settings at any time, without the app being told. */
export async function phoneReminderAllowed(): Promise<boolean> {
  return (await phone.notifications.checkPermissions()).display === 'granted';
}

/** Books the next one in the app's language; the same id replaces what was booked before. */
export async function bookPhoneReminder(title: string, body: string, now = new Date()): Promise<void> {
  const hour = phoneReminderHour();
  if (!hour || !onPhone()) return;
  await phone.notifications.schedule({
    notifications: [{ id: ID, title, body, schedule: { at: nextReminder(now, hour, localStorage.getItem(SEEN_KEY)) }, extra: { path: '/review' } }],
  });
}

/** Also on signing out: the phone may be someone else's next. */
export function turnOffPhoneReminder(): void {
  const was = phoneReminderHour();
  localStorage.removeItem(HOUR_KEY);
  localStorage.removeItem(SEEN_KEY);
  if (was && onPhone()) phone.notifications.cancel({ notifications: [{ id: ID }] }).catch(() => undefined);
}

/** This week's review has been read, so there is no reminding of it. */
export function reviewSeen(weekStart: string): void {
  localStorage.setItem(SEEN_KEY, weekStart);
}

/** The user tapped the notification. */
export function onPhoneReminderTap(open: (path: string) => void): void {
  if (!onPhone()) return;
  phone.notifications.addListener('localNotificationActionPerformed', e => {
    if (e.notification.id === ID) open('/review');
  }).catch(() => undefined);
}
