import { Component, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { IonBackButton, IonButtons, IonContent, IonHeader, IonSpinner, IonToolbar } from '@ionic/angular/standalone';
import { I18n, TPipe } from '../i18n/i18n.service';
import { Kept, SquadService } from '../services/squad.service';
import { KeepCardComponent, KeepIconComponent } from './keep.component';

/** Everything one partner has added to the thing of theirs, newest first. */
@Component({
  selector: 'app-squad-kept',
  standalone: true,
  imports: [RouterLink, TPipe, IonHeader, IonToolbar, IonButtons, IonBackButton, IonContent, IonSpinner, KeepCardComponent, KeepIconComponent],
  template: `
    <ion-header class="ion-no-border">
      <ion-toolbar><ion-buttons slot="start"><ion-back-button [defaultHref]="'/squad/' + who" color="dark" text=""></ion-back-button></ion-buttons></ion-toolbar>
    </ion-header>
    <ion-content>
      <div class="page">
        <app-keep-icon [who]="who"></app-keep-icon>
        <h1>{{ 'sq.' + who + '.keep' | t }}</h1>
        <p class="about">{{ 'sq.' + who + '.keepAbout' | t }}</p>
        @if (failed()) {
          <p class="none">{{ 'sq.loadError' | t }} <button type="button" (click)="load()">{{ 'train.retry' | t }}</button></p>
        } @else if (!kept()) {
          <ion-spinner name="crescent"></ion-spinner>
        } @else {
          @for (k of kept(); track k.id; let i = $index) {
            <article>
              <small>{{ kept()!.length - i }} · {{ day(k.at) }}</small>
              <app-keep-card [who]="who" [text]="k.text" [chosen]="k.chosen" [yes]="k.options[0]"></app-keep-card>
            </article>
          } @empty {
            <p class="none">{{ 'sq.keptEmpty' | t: { name: ('sq.' + who | t) } }}</p>
            <a [routerLink]="['/squad', who]">{{ 'sq.keptWrite' | t }}</a>
          }
        }
      </div>
    </ion-content>
  `,
  styles: `
    ion-toolbar { --background: var(--bg) !important; }
    .page { display: flex; flex-direction: column; gap: 6px; padding: 0 20px 40px; }
    .page > app-keep-icon { width: 60px; height: 60px; }
    h1 { margin: 6px 0 0; font-size: var(--fs-title1); font-weight: 700; letter-spacing: -0.02em; }
    .about { margin: 0 0 10px; font-size: var(--fs-subhead); line-height: 1.5; color: var(--ink-2); }
    article { margin-top: 8px; }
    small { display: block; margin: 0 0 5px 3px; font-size: var(--fs-caption); color: var(--ink-2); }
    .none { margin: 20px 0 10px; color: var(--ink-2); line-height: 1.5; }
    a, button { align-self: flex-start; display: inline-flex; align-items: center; min-height: 42px; padding: 0 18px; border: none; border-radius: 21px; background: var(--ink); color: var(--bg); font-size: var(--fs-subhead); font-weight: 600; text-decoration: none; }
    ion-spinner { align-self: center; margin-top: 30px; }
  `,
})
export class SquadKeptPage {
  readonly kept = signal<Kept[] | null>(null);
  readonly failed = signal(false);
  who = inject(ActivatedRoute).snapshot.paramMap.get('thread') ?? '';
  private readonly api = inject(SquadService);
  private readonly i18n = inject(I18n);

  ionViewWillEnter() {
    this.load();
  }

  load() {
    this.failed.set(false);
    this.api.kept(this.who).subscribe({ next: k => this.kept.set([...k].reverse()), error: () => this.failed.set(true) });
  }

  day(at: string): string {
    return this.i18n.date(new Date(at), { month: 'short', day: 'numeric' });
  }
}
