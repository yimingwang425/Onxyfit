import { ALLERGY_DISCLAIMER } from '../../services/dietary';
import { Component, Input, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { Router } from '@angular/router';
import {
  ModalController,
  IonHeader,
  IonToolbar,
  IonTitle,
  IonContent,
  IonButtons,
  IonButton,
  IonIcon,
  IonList,
  IonListHeader,
  IonLabel,
  IonItem,
  IonText,
} from '@ionic/angular/standalone';
import { addIcons } from 'ionicons';
import { closeCircleOutline, openOutline, chatbubbleEllipsesOutline, thumbsUpOutline, thumbsDownOutline } from 'ionicons/icons';
import { Meal } from '../../services/meal-plan';
import { AiFeedbackService, DOWN_REASONS } from '../../services/ai-feedback.service';
import { PlanService } from '../../services/plan.service';

@Component({
  selector: 'app-meal-detail',
  templateUrl: './meal-detail.component.html',
  styleUrls: ['./meal-detail.component.scss'],
  standalone: true,
  imports: [
    CommonModule,
    IonHeader,
    IonToolbar,
    IonTitle,
    IonContent,
    IonButtons,
    IonButton,
    IonIcon,
    IonList,
    IonListHeader,
    IonLabel,
    IonItem,
    IonText,
  ],
})
export class MealDetailComponent implements OnInit {
  allergyDisclaimer = ALLERGY_DISCLAIMER;

  @Input() meal!: Meal;
  /** Which meal of the plan this is ("breakfast", ...), and on which day (0 = Sunday), when known. */
  @Input() slot?: string;
  @Input() day?: number;

  downReasons = DOWN_REASONS;
  /** Where rating this meal has got to: not started, choosing a reason for a thumbs down, or sent. */
  rating: 'idle' | 'choosing' | 'sent' = 'idle';

  constructor(
    private modalCtrl: ModalController,
    private router: Router,
    private feedback: AiFeedbackService,
    private planService: PlanService
  ) {
    addIcons({ closeCircleOutline, openOutline, chatbubbleEllipsesOutline, thumbsUpOutline, thumbsDownOutline });
  }

  thumbsUp() {
    this.sendRating('UP', null);
  }

  thumbsDown() {
    this.rating = 'choosing';
  }

  chooseReason(code: string) {
    this.sendRating('DOWN', code);
  }

  /** Ratings are best effort: the user is thanked either way and never shown an error for one. */
  private sendRating(signal: 'UP' | 'DOWN', reason: string | null) {
    this.rating = 'sent';
    this.feedback
      .rate({
        feature: 'MEAL_PLAN',
        signal,
        reason,
        subject: this.meal?.name ?? null,
        planId: this.planService.getCurrentPlan()?.id ?? null,
        ref: `${this.day}:${this.slot}`,
      })
      .subscribe({ error: () => {} });
  }

  /** A real meal of the plan can be changed; a placeholder for a missing one cannot. */
  get canAskToChange(): boolean {
    return !!this.slot && this.day !== undefined && this.day >= 0 && (this.meal?.ingredients?.length ?? 0) > 0;
  }

  /** Open the assistant on this meal, so the user only has to say what they want instead. */
  async askToChange() {
    await this.modalCtrl.dismiss();
    this.router.navigate(['/assistant'], { queryParams: { day: this.day, slot: this.slot, name: this.meal.name } });
  }

  ngOnInit() {}

  dismiss() {
    this.modalCtrl.dismiss();
  }

  openLink() {
    if (this.meal.amazonLink) {
      window.open(this.meal.amazonLink, '_blank');
    }
  }
}