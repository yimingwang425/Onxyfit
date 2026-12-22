import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { AlertController, IonBackButton, IonButtons, IonContent, IonHeader, IonSpinner, IonTitle, IonToolbar, ToastController } from '@ionic/angular/standalone';
import { I18n, TPipe } from '../i18n/i18n.service';
import { AgentToken, AgentTokenService, CLIENTS, Client, MCP_URL, setupFor } from '../services/agent-token.service';

/**
 * Connect an AI assistant (Claude, Cursor...) to the user's plan through MCP: make a personal
 * access token, copy the setup for the assistant, and see or revoke the tokens made before.
 */
@Component({
  selector: 'app-connect',
  templateUrl: 'connect.page.html',
  styleUrls: ['connect.page.scss'],
  standalone: true,
  imports: [CommonModule, FormsModule, IonHeader, IonToolbar, IonTitle, IonButtons, IonBackButton, IonContent, IonSpinner, TPipe],
})
export class ConnectPage {
  readonly url = MCP_URL;
  readonly clients = CLIENTS;
  client: Client = 'claude-code';
  tokens: AgentToken[] = [];
  loading = true;
  creating = false;
  name = 'Claude';
  /** The token just made: shown on this visit only. */
  fresh: string | null = null;

  constructor(
    private agentTokens: AgentTokenService,
    private i18n: I18n,
    private toast: ToastController,
    private alerts: AlertController
  ) {}

  ionViewWillEnter() {
    this.fresh = null;
    this.load();
  }

  get setup(): string {
    return setupFor(this.client, this.fresh);
  }

  load() {
    this.loading = true;
    this.agentTokens.list().subscribe({
      next: t => {
        this.tokens = t;
        this.loading = false;
      },
      error: () => (this.loading = false),
    });
  }

  create() {
    this.creating = true;
    this.agentTokens.create(this.name).subscribe({
      next: r => {
        this.creating = false;
        this.fresh = r.value;
        this.load();
      },
      error: e => {
        this.creating = false;
        this.say(e?.status === 409 ? 'connect.tooMany' : 'connect.failed');
      },
    });
  }

  async revoke(t: AgentToken) {
    const alert = await this.alerts.create({
      header: this.i18n.t('connect.revokeTitle', { name: t.name }),
      message: this.i18n.t('connect.revokeBody'),
      buttons: [
        { text: this.i18n.t('connect.cancel'), role: 'cancel' },
        { text: this.i18n.t('connect.revoke'), role: 'destructive', handler: () => this.agentTokens.revoke(t.id).subscribe(() => this.load()) },
      ],
    });
    await alert.present();
  }

  async copy(text: string) {
    try {
      await navigator.clipboard.writeText(text);
      this.say('connect.copied');
    } catch {
      this.say('connect.copyFailed');
    }
  }

  used(iso: string | null): string {
    return iso
      ? this.i18n.t('connect.lastUsed', { when: this.i18n.date(new Date(iso), { month: 'short', day: 'numeric' }) })
      : this.i18n.t('connect.never');
  }

  private async say(key: string) {
    const t = await this.toast.create({ message: this.i18n.t(key), duration: 2200, position: 'bottom' });
    await t.present();
  }
}
