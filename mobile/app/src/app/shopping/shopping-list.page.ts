import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';
import {
  IonHeader, IonToolbar, IonTitle, IonContent, IonButtons, IonBackButton, IonIcon, IonSpinner
} from '@ionic/angular/standalone';
import { addIcons } from 'ionicons';
import { copyOutline, checkmarkOutline } from 'ionicons/icons';
import { PlanService } from '../services/plan.service';
import { buildShoppingList, ShoppingAisle } from '../services/shopping-list';

/**
 * What to buy for the next few days of the plan, added up across meals and grouped by aisle.
 * Amounts come from the plan's foods; meat, fish, rice, pasta and beans are listed raw.
 */
@Component({
  selector: 'app-shopping-list',
  standalone: true,
  imports: [CommonModule, IonHeader, IonToolbar, IonTitle, IonContent, IonButtons, IonBackButton, IonIcon, IonSpinner],
  template: `
    <ion-header class="ion-no-border">
      <ion-toolbar>
        <ion-buttons slot="start"><ion-back-button defaultHref="/tabs/tab2" color="dark"></ion-back-button></ion-buttons>
        <ion-title>Shopping list</ion-title>
      </ion-toolbar>
    </ion-header>
    <ion-content>
      <div class="page">
        <div class="range" role="radiogroup" aria-label="How many days">
          <button type="button" *ngFor="let d of [3, 7]" role="radio" [attr.aria-checked]="days === d"
                  [class.active]="days === d" (click)="setDays(d)">Next {{ d }} days</button>
        </div>

        <div class="center" *ngIf="loading"><ion-spinner name="dots"></ion-spinner></div>
        <p class="muted" *ngIf="!loading && aisles.length === 0 && extra.length === 0">
          No meal plan yet. Open <strong>Eat</strong> to get one, and its shopping list appears here.
        </p>

        <ng-container *ngIf="aisles.length > 0">
          <p class="muted small">
            For {{ meals }} meals. Leftovers are counted: each dinner is cooked with the next day's lunch.
            Meat, fish, rice, pasta and beans are listed raw, in the amount that cooks up to the plan.
          </p>
          <section class="aisle" *ngFor="let a of aisles">
            <h3>{{ a.aisle }}</h3>
            <button type="button" class="item" *ngFor="let i of a.items" [class.done]="ticked.has(i.key)" (click)="toggle(i.key)">
              <span class="box"><ion-icon *ngIf="ticked.has(i.key)" name="checkmark-outline"></ion-icon></span>
              <span class="name">{{ i.name }}</span>
              <span class="amount">{{ i.amount }}</span>
            </button>
          </section>
        </ng-container>

        <section class="aisle" *ngIf="extra.length > 0">
          <h3>From older meals</h3>
          <p class="muted small">These meals were planned before amounts were added up, so they are listed as written.</p>
          <div class="item plain" *ngFor="let line of extra"><span class="name">{{ line }}</span></div>
        </section>

        <button type="button" class="copy" *ngIf="aisles.length > 0" (click)="copy()">
          <ion-icon [name]="copied ? 'checkmark-outline' : 'copy-outline'"></ion-icon>
          {{ copied ? 'Copied' : 'Copy as text' }}
        </button>
      </div>
    </ion-content>
  `,
  styles: [`
    ion-content { --background: #FAFAFA; }
    .page { padding: 12px 20px 40px; }
    .center { display: flex; justify-content: center; padding: 24px 0; }
    .muted { color: #888; font-size: 0.88rem; line-height: 1.45; margin: 16px 4px; }
    .muted.small { font-size: 0.78rem; margin: 4px 4px 12px; }
    .range { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; margin-bottom: 12px; }
    .range button {
      border: 1px solid rgba(0,0,0,0.08); background: #fff; color: #555; border-radius: 999px; padding: 9px 0;
      font-size: 0.85rem; font-weight: 600; cursor: pointer;
    }
    .range button.active { background: #000; color: #fff; border-color: #000; }
    .aisle { background: #fff; border-radius: 20px; padding: 6px 14px 8px; margin-bottom: 12px;
      border: 1px solid rgba(0,0,0,0.04); box-shadow: 0 4px 12px rgba(0,0,0,0.03); }
    h3 { font-size: 0.72rem; font-weight: 700; text-transform: uppercase; letter-spacing: 0.05em; color: #999; margin: 10px 0 4px; }
    .item { width: 100%; display: flex; align-items: center; gap: 10px; padding: 9px 0; background: none; border: none;
      border-top: 1px solid #F3F4F6; text-align: left; cursor: pointer; color: #000; font: inherit; }
    .item:first-of-type { border-top: none; }
    .item.plain { cursor: default; }
    .box { width: 20px; height: 20px; border-radius: 6px; border: 1.5px solid #ccc; display: flex; align-items: center;
      justify-content: center; flex-shrink: 0; font-size: 0.9rem; }
    .done .box { background: #000; border-color: #000; color: #fff; }
    .name { flex: 1; font-size: 0.92rem; }
    .amount { font-size: 0.85rem; color: #666; white-space: nowrap; }
    .done .name, .done .amount { color: #bbb; text-decoration: line-through; }
    .copy { width: 100%; display: flex; align-items: center; justify-content: center; gap: 8px; margin-top: 8px;
      background: #000; color: #fff; border: none; border-radius: 999px; padding: 12px; font-weight: 700; cursor: pointer; }
  `],
})
export class ShoppingListPage {
  days = 7;
  loading = false;
  aisles: ShoppingAisle[] = [];
  extra: string[] = [];
  meals = 0;
  ticked = new Set<string>();
  copied = false;
  private planKey = '';

  constructor(private plans: PlanService) {
    addIcons({ copyOutline, checkmarkOutline });
  }

  ionViewWillEnter() {
    this.loading = true;
    // reads the plan the user has; never generates one
    this.plans.syncFromServer().subscribe({
      next: () => this.build(),
      error: () => this.build(),
    });
  }

  setDays(days: number) {
    this.days = days;
    this.build();
  }

  private build() {
    this.loading = false;
    const plan = this.plans.getCurrentPlan();
    let week: any = null;
    try {
      week = plan?.mealPlanJson ? JSON.parse(plan.mealPlanJson) : null;
    } catch {
      week = null;
    }
    const list = buildShoppingList(week, new Date().getDay(), this.days);
    this.aisles = list.aisles;
    this.extra = list.unstructured;
    this.meals = list.meals;
    this.planKey = `shopping_ticked_${plan?.id ?? 'none'}_${this.days}`;
    try {
      this.ticked = new Set(JSON.parse(localStorage.getItem(this.planKey) || '[]'));
    } catch {
      this.ticked = new Set();
    }
  }

  toggle(key: string) {
    if (this.ticked.has(key)) this.ticked.delete(key); else this.ticked.add(key);
    localStorage.setItem(this.planKey, JSON.stringify([...this.ticked]));
  }

  async copy() {
    const text = this.aisles
      .map((a) => `${a.aisle}\n` + a.items.map((i) => `- ${i.name}: ${i.amount}`).join('\n'))
      .join('\n\n');
    try {
      await navigator.clipboard.writeText(text);
      this.copied = true;
      setTimeout(() => (this.copied = false), 2000);
    } catch {
      this.copied = false;
    }
  }
}
