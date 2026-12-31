import { Component, computed, inject, signal } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { AlertController } from '@ionic/angular';
import { IonContent, IonSpinner } from '@ionic/angular/standalone';
import { Observable } from 'rxjs';
import { I18n, TPipe } from '../i18n/i18n.service';
import { MeButtonComponent } from '../components/me-button/me-button.component';
import { DataConsentComponent } from '../safety/data-consent.component';
import { SafetyService } from '../services/safety.service';
import { MAX_PARTNERS, PARTNER_IDS, PartnerId, Squad, SquadService, SquadThread } from '../services/squad.service';
import { INTRO } from './cast';
import { SquadArriveComponent } from './arrive.component';
import { SquadFaceComponent } from './face.component';
import { KeepIconComponent } from './keep.component';
import { CharacterId } from './rig';
import { SquadSceneComponent } from './scene.component';
import { Step } from './stage';

const POLL_MS = 6000;

/**
 * The squad's tab: choosing partners once, and from then on the user's squad. There is one at a time; after
 * disbanding it the user chooses again, with what is left of earlier squads below.
 */
@Component({
  selector: 'app-squad',
  standalone: true,
  imports: [NgTemplateOutlet, FormsModule, RouterLink, TPipe, IonContent, IonSpinner, MeButtonComponent, DataConsentComponent, SquadArriveComponent, SquadFaceComponent, SquadSceneComponent, KeepIconComponent],
  templateUrl: 'squad.page.html',
  styleUrls: ['squad.page.scss'],
})
export class SquadPage {
  readonly ids = PARTNER_IDS;
  readonly intro = INTRO;
  readonly hours = Array.from({ length: 18 }, (_, i) => i + 5);
  readonly squad = signal<Squad | null>(null);
  readonly loaded = signal(false);
  readonly failed = signal(false);
  /** There is no squad now: the first time, or after disbanding one. */
  readonly choosing = computed(() => !this.squad()?.partners.length);
  readonly settings = signal(false);
  readonly chosen = signal<PartnerId[]>([]);
  readonly looking = signal<PartnerId>('juno');
  readonly saving = signal(false);
  readonly error = signal('');
  readonly needsConsent = signal(false);
  agreed = false;
  hour = 19;

  /** What is on stage at the top: the last thing somebody did in the group, or the first partner being themselves. */
  readonly scene = computed<{ cast: CharacterId[]; steps: Step[] } | null>(() => {
    const s = this.squad();
    if (!s?.partners.length) return null;
    const last = s.threads[0]?.last;
    return last?.payload.steps && last.who !== 'coach' ? { cast: [last.who as CharacterId], steps: last.payload.steps } : { cast: [s.partners[0]], steps: INTRO[s.partners[0]] };
  });

  readonly days = computed(() => {
    const at = this.squad()?.createdAt;
    return at ? Math.round((midnight(new Date()) - midnight(new Date(at))) / 86_400_000) + 1 : 0;
  });

  /** Everyone who may be asked not to write first. */
  readonly writers = computed<string[]>(() => [...(this.squad()?.partners ?? []), 'coach']);

  private readonly api = inject(SquadService);
  private readonly safety = inject(SafetyService);
  private readonly i18n = inject(I18n);
  private readonly alerts = inject(AlertController);
  private readonly router = inject(Router);
  private timer?: ReturnType<typeof setInterval>;

  ionViewWillEnter() {
    this.load();
    this.safety.load().subscribe({ next: s => this.needsConsent.set(!!s && !s.aiConsentAt), error: () => undefined });
    clearInterval(this.timer);
    this.timer = setInterval(() => {
      if (!document.hidden && this.squad()) this.load();
    }, POLL_MS);
  }

  ionViewWillLeave() {
    clearInterval(this.timer);
  }

  load() {
    this.api.load().subscribe({
      next: s => {
        this.failed.set(false);
        this.loaded.set(true);
        this.squad.set(s);
      },
      error: () => {
        this.loaded.set(true);
        if (!this.squad()) this.failed.set(true);
      },
    });
  }

  name(who: string): string {
    return this.i18n.t(`sq.${who}`);
  }

  names(who: string[]): string {
    return who.map(w => this.name(w)).join(this.i18n.t('sq.comma'));
  }

  title(t: SquadThread): string {
    return t.id === 'group' ? this.i18n.t('sq.group') : this.name(t.id);
  }

  preview(t: SquadThread): string {
    if (t.typing) return this.i18n.t('sq.typing');
    const m = t.last;
    if (!m) return this.i18n.t(t.id === 'group' ? 'sq.noneYet' : `sq.${t.id}.line`);
    const text = m.payload.danger ? this.i18n.t('sq.help.short') : m.text || this.i18n.t('sq.didSomething');
    return t.id === 'group' && m.who !== 'app' ? `${m.who === 'user' ? this.i18n.t('sq.you') : this.name(m.who)}${this.i18n.t('sq.colon')}${text}` : text;
  }

  day(at: string): string {
    return this.i18n.date(new Date(at), { month: 'short', day: 'numeric' });
  }

  when(at: string): string {
    const d = new Date(at), today = d.toDateString() === new Date().toDateString();
    return this.i18n.date(d, today ? { hour: '2-digit', minute: '2-digit', hour12: false } : { month: 'numeric', day: 'numeric' });
  }

  muted(who: string): boolean {
    return !!this.squad()?.muted.includes(who);
  }

  // ------------------------------------------------------------------ choosing

  pick(id: PartnerId) {
    this.looking.set(id);
    this.error.set('');
    this.chosen.update(c => (c.includes(id) ? c.filter(x => x !== id) : [...c, id].slice(-MAX_PARTNERS)));
  }

  save() {
    if (!this.chosen().length || this.saving() || (this.needsConsent() && !this.agreed)) return;
    this.saving.set(true);
    const go = () => {
      this.api.create({ partners: this.chosen(), trainHour: +this.hour }).subscribe({
        next: s => {
          this.saving.set(false);
          this.squad.set(s);
          this.chosen.set([]);
          this.router.navigate(['/squad/group']);
        },
        error: e => {
          this.saving.set(false);
          this.error.set(this.i18n.t(e?.status === 403 ? 'sq.adults' : 'common.notSavedMessage'));
        },
      });
    };
    if (!this.needsConsent()) return go();
    this.safety.update({ aiConsent: true }).subscribe({
      next: () => {
        this.needsConsent.set(false);
        go();
      },
      error: () => {
        this.saving.set(false);
        this.error.set(this.i18n.t('common.notSavedMessage'));
      },
    });
  }

  // ------------------------------------------------------------------ settings

  set(change: Parameters<SquadService['update']>[0]) {
    this.api.update(change).subscribe({ next: s => this.squad.set(s), error: () => this.load() });
  }

  toggleMute(who: string) {
    const muted = this.squad()?.muted ?? [];
    this.set({ muted: muted.includes(who) ? muted.filter(m => m !== who) : [...muted, who] });
  }

  breakUp() {
    return this.ask('sq.leaveAsk', 'sq.leave', () => this.api.breakUp());
  }

  deleteEverything() {
    return this.ask('sq.eraseAsk', 'sq.erase', () => this.api.deleteEverything());
  }

  private async ask(message: string, yes: string, act: () => Observable<void>) {
    const alert = await this.alerts.create({
      message: this.i18n.t(message),
      buttons: [
        { text: this.i18n.t('common.cancel'), role: 'cancel' },
        {
          text: this.i18n.t(yes),
          role: 'destructive',
          handler: () => {
            const after = () => {
              this.settings.set(false);
              this.load();
            };
            act().subscribe({ next: after, error: after });
          },
        },
      ],
    });
    await alert.present();
  }
}

function midnight(d: Date): number {
  return Date.UTC(d.getFullYear(), d.getMonth(), d.getDate());
}
