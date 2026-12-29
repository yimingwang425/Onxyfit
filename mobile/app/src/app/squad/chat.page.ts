import { Component, ElementRef, computed, effect, inject, signal, viewChild } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { ActionSheetController, AlertController } from '@ionic/angular';
import { IonBackButton, IonButtons, IonContent, IonFooter, IonHeader, IonSpinner, IonToolbar } from '@ionic/angular/standalone';
import { I18n, TPipe } from '../i18n/i18n.service';
import { SQUAD_MAX_TEXT, Squad, SquadChat, SquadMessage, SquadService } from '../services/squad.service';
import { ComposerComponent } from '../support/chat.component';
import { SquadFaceComponent } from './face.component';
import { SquadHelpComponent } from './help-card.component';
import { CharacterId } from './rig';
import { SquadSceneComponent } from './scene.component';
import { breakDue } from './time-spent';

/** How often an open chat asks for news: while somebody is typing or drawing, and otherwise. */
export const FAST_MS = 1500;
export const SLOW_MS = 6000;

export interface Line {
  m: SquadMessage;
  /** The first of a run by the same person: shows who it is. */
  first: boolean;
  /** The last of a run: carries the face. */
  last: boolean;
  /** Set where a new stretch of time begins. */
  time: string;
}

/** One chat with the squad: the group, or one partner alone. */
@Component({
  selector: 'app-squad-chat',
  standalone: true,
  imports: [RouterLink, TPipe, IonHeader, IonToolbar, IonButtons, IonBackButton, IonContent, IonFooter, IonSpinner, ComposerComponent, SquadFaceComponent, SquadSceneComponent, SquadHelpComponent],
  templateUrl: 'chat.page.html',
  styleUrls: ['chat.page.scss'],
})
export class SquadChatPage {
  readonly max = SQUAD_MAX_TEXT;
  readonly thread = signal('group');
  readonly squad = signal<Squad | null>(null);
  readonly messages = signal<SquadMessage[]>([]);
  readonly typing = signal(false);
  readonly stuck = signal(false);
  readonly left = signal<number | null>(null);
  readonly loaded = signal(false);
  readonly sending = signal(false);
  readonly error = signal('');
  readonly rest = signal(false);
  /** News below while the user reads further up. */
  readonly below = signal(false);

  /** Somebody's picture is on its way: that already shows they are busy. */
  readonly drawing = computed(() => this.messages().some(m => m.payload.drawing));
  readonly people = computed<CharacterId[]>(() => (this.thread() === 'group' ? [...(this.squad()?.partners ?? []), 'coach'] : [this.thread() as CharacterId]));
  readonly lines = computed<Line[]>(() => {
    const all = this.messages();
    return all.map((m, i) => {
      const gap = i === 0 || +new Date(m.at) - +new Date(all[i - 1].at) > 30 * 60_000;
      const next = all[i + 1];
      return {
        m,
        first: gap || all[i - 1].who !== m.who,
        last: !next || next.who !== m.who || +new Date(next.at) - +new Date(m.at) > 30 * 60_000,
        time: gap ? this.stamp(m.at) : '',
      };
    });
  });
  /** The user's last message that the squad has read, and the last that it has not: the only two that carry ticks. */
  readonly lastRead = computed(() => this.messages().filter(m => m.who === 'user' && m.read).pop()?.id ?? 0);

  private readonly content = viewChild.required(IonContent);
  private readonly list = viewChild<ElementRef<HTMLElement>>('list');
  private readonly composer = viewChild(ComposerComponent);
  private readonly api = inject(SquadService);
  private readonly i18n = inject(I18n);
  private readonly route = inject(ActivatedRoute);
  private readonly alerts = inject(AlertController);
  private readonly sheets = inject(ActionSheetController);
  private timer?: ReturnType<typeof setTimeout>;
  private open = false;
  /** Counts what the user did, so an answer to an older question never overwrites a newer one. */
  private turn = 0;
  private lastSeen = 0;

  constructor() {
    effect(() => {
      const all = this.messages(), last = all.length ? all[all.length - 1] : null;
      this.typing();
      this.stuck();
      if (last) this.follow(last);
    });
  }

  ionViewWillEnter() {
    this.thread.set(this.route.snapshot.paramMap.get('thread') || 'group');
    this.open = true;
    this.api.load().subscribe({ next: s => this.squad.set(s), error: () => undefined });
    this.poll();
  }

  ionViewWillLeave() {
    this.open = false;
    clearTimeout(this.timer);
    this.api.refreshUnread().subscribe({ error: () => undefined });
  }

  private poll() {
    clearTimeout(this.timer);
    if (!this.open) return;
    if (document.hidden) {
      this.timer = setTimeout(() => this.poll(), SLOW_MS);
      return;
    }
    if (breakDue(Date.now())) this.rest.set(true);
    const turn = this.turn;
    this.api.read(this.thread()).subscribe({
      next: c => {
        if (turn === this.turn) this.take(c);
        this.again();
      },
      error: () => {
        if (!this.loaded()) this.error.set(this.i18n.t('sq.loadError'));
        this.again();
      },
    });
  }

  private again() {
    clearTimeout(this.timer);
    const busy = this.typing() || this.drawing();
    if (this.open) this.timer = setTimeout(() => this.poll(), busy ? FAST_MS : SLOW_MS);
  }

  private take(c: SquadChat) {
    this.loaded.set(true);
    this.error.set('');
    this.messages.set(c.messages);
    this.typing.set(c.typing);
    this.stuck.set(c.stuck);
    this.left.set(c.left);
  }

  /** Stay with the conversation when at the bottom or when the user just wrote; otherwise only say there is more. */
  private follow(last: SquadMessage) {
    const first = !this.lastSeen, fresh = last.id !== this.lastSeen;
    this.lastSeen = last.id;
    setTimeout(async () => {
      const el = await this.content().getScrollElement?.();
      if (!el) return;
      const near = el.scrollHeight - el.scrollTop - el.clientHeight < 420;
      if (first || near || (fresh && last.who === 'user')) this.toEnd(first ? 0 : 200);
      else if (fresh) this.below.set(true);
    });
  }

  toEnd(ms = 200) {
    this.below.set(false);
    this.content().scrollToBottom?.(ms);
  }

  scrolled(e: Event) {
    const el = e.target as unknown as { getScrollElement?: () => Promise<HTMLElement> };
    if (this.below()) el.getScrollElement?.().then(s => s.scrollHeight - s.scrollTop - s.clientHeight < 60 && this.below.set(false));
  }

  // ------------------------------------------------------------------ writing

  send(text: string) {
    this.write(text, undefined, () => {
      const c = this.composer();
      if (c) c.text = '';
    });
  }

  tap(m: SquadMessage, option: string) {
    if (!m.payload.chosen) this.write(option, m.id);
  }

  private write(text: string, reply?: number, then?: () => void) {
    if (this.sending()) return;
    this.sending.set(true);
    this.turn++;
    this.api.write(this.thread(), text, reply).subscribe({
      next: c => {
        this.sending.set(false);
        this.turn++;
        then?.();
        // they pick it up a moment after this answer was made
        this.take({ ...c, typing: true });
        this.again();
      },
      error: e => {
        this.sending.set(false);
        this.error.set(this.i18n.t(e?.status === 429 ? 'sq.limit' : 'sq.notSent'));
        this.again();
      },
    });
  }

  retry() {
    this.turn++;
    this.stuck.set(false);
    this.typing.set(true);
    this.api.retry(this.thread()).subscribe({
      next: c => {
        this.turn++;
        this.take(c);
        this.again();
      },
      error: () => {
        this.typing.set(false);
        this.stuck.set(true);
      },
    });
  }

  // ------------------------------------------------------------------ the menu

  async menu() {
    const who = this.thread(), muted = !!this.squad()?.muted.includes(who);
    const sheet = await this.sheets.create({
      buttons: [
        ...(who === 'group' ? [] : [{ text: this.i18n.t(muted ? 'sq.unmute' : 'sq.mute', { name: this.name(who) }), handler: () => this.toggleMute(who) }]),
        { text: this.i18n.t(this.squad()?.quietToday ? 'sq.quietOff' : 'sq.quietOn'), handler: () => this.change({ quietToday: !this.squad()?.quietToday }) },
        { text: this.i18n.t('sq.clear'), role: 'destructive', handler: () => void this.clear() },
        { text: this.i18n.t('common.cancel'), role: 'cancel' },
      ],
    });
    await sheet.present();
  }

  private toggleMute(who: string) {
    const muted = this.squad()?.muted ?? [];
    this.change({ muted: muted.includes(who) ? muted.filter(m => m !== who) : [...muted, who] });
  }

  private change(c: Parameters<SquadService['update']>[0]) {
    this.api.update(c).subscribe({ next: s => this.squad.set(s), error: () => this.error.set(this.i18n.t('common.notSavedMessage')) });
  }

  private async clear() {
    const alert = await this.alerts.create({
      message: this.i18n.t('sq.clearAsk'),
      buttons: [
        { text: this.i18n.t('common.cancel'), role: 'cancel' },
        {
          text: this.i18n.t('sq.clear'),
          role: 'destructive',
          handler: () => {
            this.turn++;
            this.api.clear(this.thread()).subscribe({ next: c => this.take(c), error: () => this.error.set(this.i18n.t('common.notSavedMessage')) });
          },
        },
      ],
    });
    await alert.present();
  }

  // ------------------------------------------------------------------ words

  name(who: string): string {
    return this.i18n.t(`sq.${who}`);
  }

  title(): string {
    return this.thread() === 'group' ? this.i18n.t('sq.group') : this.name(this.thread());
  }

  under(): string {
    if (this.typing()) return this.i18n.t('sq.typing');
    return this.thread() === 'group' ? this.people().map(p => this.name(p)).join(this.i18n.t('sq.comma')) : this.i18n.t('sq.isAi');
  }

  /** Who is on stage: everyone the steps name, starting with whoever sent it. */
  cast(m: SquadMessage): CharacterId[] {
    return [m.who as CharacterId];
  }

  label(m: SquadMessage): string {
    return m.payload.stage && this.i18n.lang() === 'zh' ? m.payload.stage : this.i18n.t('sq.sceneOf', { name: this.name(m.who) });
  }

  private stamp(at: string): string {
    const d = new Date(at), today = d.toDateString() === new Date().toDateString();
    return this.i18n.date(d, today ? { hour: '2-digit', minute: '2-digit', hour12: false } : { month: 'short', day: 'numeric', hour: '2-digit', minute: '2-digit', hour12: false });
  }
}
