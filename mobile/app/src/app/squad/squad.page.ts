import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { AlertController } from '@ionic/angular';
import { IonContent, IonSpinner } from '@ionic/angular/standalone';
import { I18n, TPipe } from '../i18n/i18n.service';
import { MeButtonComponent } from '../components/me-button/me-button.component';
import { AiConsentComponent } from '../safety/ai-consent.component';
import { SafetyService } from '../services/safety.service';
import { MAX_PARTNERS, PARTNER_IDS, PartnerId, Squad, SquadService, SquadThread } from '../services/squad.service';
import { INTRO } from './cast';
import { SquadArriveComponent } from './arrive.component';
import { SquadFaceComponent } from './face.component';
import { CharacterId } from './rig';
import { SquadSceneComponent } from './scene.component';
import { Step } from './stage';

const POLL_MS = 6000;

/** The squad's tab: choosing partners the first time, then their chats, and how much they may write. */
@Component({
  selector: 'app-squad',
  standalone: true,
  imports: [FormsModule, RouterLink, TPipe, IonContent, IonSpinner, MeButtonComponent, AiConsentComponent, SquadArriveComponent, SquadFaceComponent, SquadSceneComponent],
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
  /** Choosing who is in it: the first time, or to change it. */
  readonly choosing = signal(false);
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
    if (!s) return null;
    const last = s.threads[0]?.last;
    return last?.payload.steps && last.who !== 'coach' ? { cast: [last.who as CharacterId], steps: last.payload.steps } : { cast: [s.partners[0]], steps: INTRO[s.partners[0]] };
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
        if (!s) this.choosing.set(true);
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

  change() {
    this.chosen.set([...(this.squad()?.partners ?? [])]);
    this.looking.set(this.chosen()[0] ?? 'juno');
    this.settings.set(false);
    this.choosing.set(true);
  }

  save() {
    if (!this.chosen().length || this.saving() || (this.needsConsent() && !this.agreed)) return;
    this.saving.set(true);
    const go = () => {
      const had = !!this.squad();
      (had ? this.api.update({ partners: this.chosen() }) : this.api.create({ partners: this.chosen(), trainHour: +this.hour })).subscribe({
        next: s => {
          this.saving.set(false);
          this.squad.set(s);
          this.choosing.set(false);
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

  async breakUp() {
    const alert = await this.alerts.create({
      message: this.i18n.t('sq.leaveAsk'),
      buttons: [
        { text: this.i18n.t('common.cancel'), role: 'cancel' },
        {
          text: this.i18n.t('sq.leave'),
          role: 'destructive',
          handler: () => {
            this.api.breakUp().subscribe({
              next: () => {
                this.squad.set(null);
                this.settings.set(false);
                this.chosen.set([]);
                this.choosing.set(true);
              },
              error: () => this.load(),
            });
          },
        },
      ],
    });
    await alert.present();
  }
}
