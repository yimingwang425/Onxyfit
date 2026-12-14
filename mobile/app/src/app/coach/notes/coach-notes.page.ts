import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';
import {
  IonHeader, IonToolbar, IonTitle, IonContent, IonButtons, IonBackButton, IonSpinner, IonIcon
} from '@ionic/angular/standalone';
import { addIcons } from 'ionicons';
import { trashOutline } from 'ionicons/icons';
import { CoachNote, CoachService } from '../../services/coach.service';

const CATEGORY_LABELS: Record<CoachNote['category'], string> = {
  INJURY: 'Injury',
  SCHEDULE: 'Schedule',
  PREFERENCE: 'Preference',
  GOAL: 'Goal',
  OTHER: 'Other',
};

/**
 * What the coach remembers about the user. Everything it keeps is shown here and can be deleted:
 * the user stays in control of their own memory.
 */
@Component({
  selector: 'app-coach-notes',
  standalone: true,
  imports: [CommonModule, IonHeader, IonToolbar, IonTitle, IonContent, IonButtons, IonBackButton, IonSpinner, IonIcon],
  template: `
    <ion-header class="ion-no-border">
      <ion-toolbar>
        <ion-buttons slot="start">
          <ion-back-button defaultHref="/coach" color="dark"></ion-back-button>
        </ion-buttons>
        <ion-title>What your coach remembers</ion-title>
      </ion-toolbar>
    </ion-header>

    <ion-content>
      <div class="page">
        <p class="lead">
          Things you told the coach about yourself, so its advice fits you. Injuries are forgotten after 30 days.
          Delete anything that no longer holds.
        </p>

        <div class="center" *ngIf="loading"><ion-spinner name="dots"></ion-spinner></div>
        <p class="empty" *ngIf="!loading && failed">Your notes couldn't be loaded. Please try again.</p>
        <p class="empty" *ngIf="!loading && !failed && notes.length === 0">
          Nothing yet. Tell the coach about an injury, your schedule or a goal, and it will keep it here.
        </p>

        <div class="note" *ngFor="let n of notes">
          <div class="note-body">
            <span class="badge" [class.injury]="n.category === 'INJURY'">{{ label(n) }}</span>
            <p>{{ n.text }}</p>
            <small>Since {{ n.createdAt | date: 'd MMM' }}<ng-container *ngIf="n.expiresAt"> · until {{ n.expiresAt | date: 'd MMM' }}</ng-container></small>
          </div>
          <button type="button" aria-label="Delete this note" [disabled]="deleting === n.id" (click)="remove(n)">
            <ion-icon name="trash-outline"></ion-icon>
          </button>
        </div>
      </div>
    </ion-content>
  `,
  styles: [`
    ion-content { --background: #f8f9fa; }
    .page { padding: 16px; }
    .lead { font-size: 0.88rem; line-height: 1.45; color: #555; margin: 0 0 16px 0; }
    .center { display: flex; justify-content: center; padding: 24px 0; }
    .empty { font-size: 0.9rem; color: #888; text-align: center; padding: 24px 8px; }
    .note {
      display: flex; align-items: flex-start; gap: 12px; background: #fff; border-radius: 18px;
      padding: 14px 16px; margin-bottom: 10px; box-shadow: 0 4px 12px rgba(0,0,0,0.03);
    }
    .note-body { flex: 1; min-width: 0; }
    .note-body p { margin: 6px 0 4px 0; font-size: 0.95rem; line-height: 1.4; }
    .note-body small { color: #999; font-size: 0.75rem; }
    .badge {
      display: inline-block; font-size: 0.7rem; font-weight: 700; text-transform: uppercase; letter-spacing: 0.04em;
      background: #f0f1f4; color: #555; border-radius: 999px; padding: 3px 8px;
    }
    .badge.injury { background: #fff2d6; color: #8a5a00; }
    button { background: none; border: none; color: #999; font-size: 1.2rem; padding: 4px; cursor: pointer; line-height: 0; }
  `],
})
export class CoachNotesPage {
  notes: CoachNote[] = [];
  loading = false;
  failed = false;
  deleting: number | null = null;

  constructor(private coach: CoachService) {
    addIcons({ trashOutline });
  }

  ionViewWillEnter() {
    this.loading = true;
    this.failed = false;
    this.coach.notes().subscribe({
      next: (notes) => {
        this.notes = notes;
        this.loading = false;
      },
      error: () => {
        this.loading = false;
        this.failed = true;
      }
    });
  }

  label(note: CoachNote): string {
    return CATEGORY_LABELS[note.category] ?? note.category;
  }

  remove(note: CoachNote) {
    this.deleting = note.id;
    this.coach.deleteNote(note.id).subscribe({
      next: () => {
        this.notes = this.notes.filter((n) => n.id !== note.id);
        this.deleting = null;
      },
      error: () => {
        this.deleting = null;
      }
    });
  }
}
