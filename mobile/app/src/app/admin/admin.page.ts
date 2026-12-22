import { Component, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { IonBackButton, IonButtons, IonHeader, IonTitle, IonToolbar } from '@ionic/angular/standalone';
import { I18n, TPipe } from '../i18n/i18n.service';
import { AdminService, InboxItem, Overview, SupportDetail } from '../services/admin.service';
import { POLL_MS, lastId } from '../services/support.service';
import { ComposerComponent, SupportThreadComponent } from '../support/chat.component';

type View = 'inbox' | 'numbers';
interface AiRow {
  feature: string;
  good: number | null;
  rated: number;
}

/**
 * The admin console: the support inbox and how the app is doing. On a computer the inbox and the
 * conversation sit side by side; on a phone the conversation covers the list.
 */
@Component({
  selector: 'app-admin',
  standalone: true,
  templateUrl: 'admin.page.html',
  styleUrls: ['admin.page.scss'],
  imports: [CommonModule, TPipe, SupportThreadComponent, ComposerComponent, IonHeader, IonToolbar, IonTitle, IonButtons, IonBackButton],
})
export class AdminPage {
  readonly numbers: (keyof Overview)[] = ['users', 'newUsers', 'active', 'withPlan', 'trials', 'paid'];
  readonly templates = ['hello', 'more', 'doctor', 'solved'];
  view: View = 'inbox';
  closed = false;
  inbox: InboxItem[] | null = null;
  current: SupportDetail | null = null;
  overview: Overview | null = null;
  ai: AiRow[] = [];
  sending = false;
  error = '';
  @ViewChild(ComposerComponent) composer?: ComposerComponent;
  private timer?: ReturnType<typeof setInterval>;

  constructor(private admin: AdminService, private i18n: I18n) {}

  /** Who is waiting for an answer: from the list, which is kept fresh, or the server's count while closed ones are listed. */
  get waiting(): number {
    return this.inbox && !this.closed ? this.inbox.filter(i => i.waiting).length : (this.overview?.waiting ?? 0);
  }

  ionViewWillEnter() {
    this.refresh();
    this.loadNumbers();
    clearInterval(this.timer);
    this.timer = setInterval(() => {
      if (!document.hidden) this.refresh();
    }, POLL_MS);
  }

  ionViewWillLeave() {
    clearInterval(this.timer);
  }

  show(view: View) {
    this.view = view;
    if (view === 'numbers') this.loadNumbers();
  }

  showClosed(closed: boolean) {
    if (closed === this.closed) return;
    this.closed = closed;
    this.inbox = null;
    this.current = null;
    this.refresh();
  }

  open(item: InboxItem) {
    if (this.current?.thread.id === item.id) return;
    this.error = '';
    this.admin.open(item.id).subscribe({
      next: d => {
        this.current = d;
        item.unread = 0;
        if (this.composer) this.composer.text = '';
      },
      error: () => this.fail(),
    });
  }

  use(template: string) {
    if (!this.composer) return;
    // written in the user's language, not the console's
    const zh = this.current?.client ? this.current.client.startsWith('zh') : this.i18n.lang() === 'zh';
    this.composer.text = this.i18n.in(zh ? 'zh' : 'en', 'admin.tpl.' + template + '.text');
  }

  reply(text: string) {
    const id = this.current?.thread.id;
    if (!id) return;
    this.sending = true;
    this.error = '';
    this.admin.reply(id, text).subscribe({
      next: d => {
        this.sending = false;
        this.adopt(d);
        if (this.composer) this.composer.text = '';
        this.refresh();
      },
      error: () => {
        this.sending = false;
        this.fail();
      },
    });
  }

  setClosed(closed: boolean) {
    const id = this.current?.thread.id;
    if (!id) return;
    this.admin.setClosed(id, closed).subscribe({
      next: () => {
        this.current = null;
        this.refresh();
      },
      error: () => this.fail(),
    });
  }

  ago(at: string): string {
    const minutes = Math.max(0, Math.round((Date.now() - +new Date(at)) / 60_000));
    if (minutes < 60) return this.i18n.t('admin.min', { n: minutes });
    return minutes < 60 * 24 ? this.i18n.t('admin.hr', { n: Math.round(minutes / 60) }) : this.i18n.t('admin.day', { n: Math.round(minutes / 1440) });
  }

  /** The list, and the conversation on screen: a reply being written stays as it is. */
  private refresh() {
    const closed = this.closed;
    this.admin.inbox(closed).subscribe({
      next: list => {
        if (closed === this.closed) this.inbox = list;
      },
      error: () => (this.inbox ? undefined : this.fail()),
    });
    const id = this.current?.thread.id;
    if (id && this.view === 'inbox') this.admin.open(id).subscribe({ next: d => this.adopt(d), error: () => undefined });
  }

  /** Only if it is still the conversation on screen, and not older than what is shown. */
  private adopt(d: SupportDetail) {
    const shown = this.current;
    if (shown?.thread.id === d.thread.id && lastId(d.messages) >= lastId(shown.messages)) this.current = d;
  }

  private loadNumbers() {
    this.admin.overview().subscribe({ next: o => (this.overview = o), error: () => this.fail() });
    this.admin.aiQuality().subscribe({
      next: q => {
        this.ai = Object.entries<any>(q?.feedback?.features ?? {})
          .map(([feature, f]) => {
            const rated = f.up + f.down + f.accepted + f.declined;
            return { feature, rated, good: rated ? (f.up + f.accepted) / rated : null };
          })
          .filter(r => r.rated > 0);
      },
      error: () => undefined,
    });
  }

  private fail() {
    this.error = this.i18n.t('admin.failed');
  }
}
