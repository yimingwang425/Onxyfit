import { Component, ElementRef, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { IonBackButton, IonButtons, IonContent, IonHeader, IonIcon, IonTitle, IonToolbar } from '@ionic/angular/standalone';
import { addIcons } from 'ionicons';
import { addOutline, cameraOutline, refreshOutline } from 'ionicons/icons';
import { ArcComponent } from '../components/arc/arc.component';
import { I18n, TPipe } from '../i18n/i18n.service';
import { MealSlot, SLOTS, photoToJpegBase64, slotForNow } from '../services/food-log.service';
import { Choice, Dish, OrderBudget, OrderService, Pick, mergeDishes, pickItems, pickRange } from '../services/order.service';

/** A menu is small print, so it is sent larger than a photo of food. */
const MENU_PHOTO_SIDE = 1600;

/**
 * Eating out: point the camera at a menu (or paste it, or say what kind of place it is) and see
 * which order fits what is left of today, with the changes worth asking for. One tap logs it.
 */
@Component({
  selector: 'app-order',
  standalone: true,
  templateUrl: 'order.page.html',
  styleUrls: ['order.page.scss'],
  imports: [
    CommonModule, FormsModule, RouterLink, TPipe, ArcComponent, IonHeader, IonToolbar, IonTitle, IonContent, IonButtons, IonBackButton, IonIcon,
  ],
})
export class OrderPage {
  @ViewChild('photoInput') photoInput?: ElementRef<HTMLInputElement>;

  readonly slots = SLOTS;
  readonly places = ['noodles', 'rice', 'burger', 'hotpot', 'salad', 'hawker'];
  slot: MealSlot = slotForNow();
  budget: OrderBudget | null = null;

  text = '';
  reading = false;
  choosing = false;
  logging: number | null = null;

  dishes: Dish[] = [];
  typical = false;
  unread: string[] = [];
  choice: Choice | null = null;
  showOthers = false;
  error: string | null = null;

  constructor(private order: OrderService, private router: Router, private route: ActivatedRoute, private i18n: I18n) {
    addIcons({ cameraOutline, addOutline, refreshOutline });
  }

  ionViewWillEnter() {
    const slot = this.route.snapshot.queryParamMap.get('slot');
    if (slot && SLOTS.some(s => s.value === slot)) this.slot = slot as MealSlot;
    this.loadBudget();
  }

  // ------------------------------------------------------------------ what is left

  setSlot(slot: MealSlot) {
    if (slot === this.slot) return;
    this.slot = slot;
    // the menu is already read: another meal of the day only needs choosing again
    if (this.dishes.length) this.choose();
    else this.loadBudget();
  }

  private loadBudget() {
    const slot = this.slot;
    this.order.budget(slot).subscribe({
      next: b => {
        if (slot === this.slot) this.budget = b;
      },
      error: () => (this.error = this.i18n.t('order.errBudget')),
    });
  }

  /** "Today 2,310 · eaten 570 · 1,050 kept for dinner and snack" */
  get budgetLine(): string {
    const b = this.budget;
    if (!b?.kcal) return '';
    const n = (v: number | null) => (v ?? 0).toLocaleString();
    const parts = [
      this.i18n.t(b.training ? 'order.dayTraining' : 'order.dayRest', { kcal: n(b.dayKcal) }),
      this.i18n.t('order.eaten', { kcal: n(b.eatenKcal) }),
    ];
    if (b.keptFor.length) parts.push(this.i18n.t('order.kept', { kcal: n(b.keptKcal), slots: this.slotList(b.keptFor) }));
    return parts.join(' · ');
  }

  slotList(slots: MealSlot[]): string {
    const names = slots.map(s => this.i18n.t('slot.' + s));
    if (this.i18n.lang() === 'zh') return names.join('、');
    return names.map(n => n.toLowerCase()).join(' and ');
  }

  // ------------------------------------------------------------------ reading the menu

  pickPhoto() {
    this.error = null;
    this.photoInput?.nativeElement.click();
  }

  async onPhoto(event: Event) {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = '';
    if (!file) return;
    this.reading = true;
    try {
      this.read({ image: await photoToJpegBase64(file, MENU_PHOTO_SIDE) });
    } catch {
      this.reading = false;
      this.error = this.i18n.t('fl.errFile');
    }
  }

  readText(text = this.text) {
    if (text.trim()) this.read({ text: text.trim() });
  }

  readPlace(key: string) {
    this.readText(this.i18n.t('order.place.' + key));
  }

  private read(input: { image?: string; text?: string }) {
    this.reading = true;
    this.error = null;
    this.order.read(input).subscribe({
      next: menu => {
        this.reading = false;
        if (!menu.isMenu || !menu.dishes.length) {
          this.error = this.i18n.t('order.notMenu');
          return;
        }
        // a second page adds to the first; "what such a place sells" gives way to a real menu
        this.dishes = this.typical || menu.typical ? menu.dishes : mergeDishes(this.dishes, menu.dishes);
        this.typical = menu.typical;
        this.unread = menu.unread ?? [];
        this.choose();
      },
      error: (e: HttpErrorResponse) => {
        this.reading = false;
        this.error = this.message(e, 'order.errRead');
      },
    });
  }

  private choose() {
    const slot = this.slot;
    this.choosing = true;
    this.error = null;
    this.order.choose(slot, this.dishes).subscribe({
      next: c => {
        if (slot !== this.slot) return;
        this.choosing = false;
        this.choice = c;
        this.budget = c.budget;
      },
      error: (e: HttpErrorResponse) => {
        if (slot !== this.slot) return;
        this.choosing = false;
        this.choice = null;
        this.error = this.message(e, 'order.errRead');
      },
    });
  }

  startOver() {
    this.dishes = [];
    this.choice = null;
    this.unread = [];
    this.typical = false;
    this.showOthers = false;
    this.text = '';
    this.error = null;
  }

  // ------------------------------------------------------------------ the picks

  /** The changes in words: "half the rice, add a tea egg"; empty when it is right as it comes. */
  changes(pick: Pick): string {
    const words = pick.changes.map(c => {
      if (c !== 'half_staple') return this.i18n.t('order.change.' + c);
      const staples = this.dishes[pick.dish].foods.filter(f => f.role === 'staple');
      const kind = staples.sort((a, b) => b.kcal - a.kcal)[0]?.food ?? '';
      const key = /rice(?! noodle)/.test(kind) ? 'rice' : /noodle|pasta|spaghetti|macaroni/.test(kind) ? 'noodles' : /bread|bun|tortilla|roll/.test(kind) ? 'bread' : 'staple';
      return this.i18n.t('order.half.' + key);
    });
    if (pick.with !== null) words.push(this.i18n.t('order.add', { name: this.dishes[pick.with].name }));
    return words.join(this.i18n.lang() === 'zh' ? '，' : ', ');
  }

  range(pick: Pick) {
    return pickRange(pick, this.dishes);
  }

  percent(value: number, target: number | null | undefined): number {
    return target ? (value / target) * 100 : 0;
  }

  /** Why a dish is left out: the user's allergens it has or usually has, then the foods they avoid. */
  reason(b: { allergens: string[]; avoid: string[] }): string {
    const names = [...b.allergens.map(a => this.i18n.t('allergen.' + a)), ...b.avoid];
    return names.join(this.i18n.lang() === 'zh' ? '、' : ', ');
  }

  log(pick: Pick, index: number) {
    if (this.logging !== null) return;
    this.logging = index;
    this.error = null;
    const changes = this.changes(pick);
    const name = this.dishes[pick.dish].name;
    const title = changes ? this.i18n.t('order.title', { name, changes }) : name;
    this.order.log(this.slot, title, pickItems(pick, this.dishes, this.i18n.lang() === 'zh')).subscribe({
      next: () => {
        this.logging = null;
        this.startOver();
        // the food page shows it against today, and offers to adjust the rest of the day if needed
        this.router.navigate(['/food'], { queryParams: { slot: this.slot, logged: 1 }, replaceUrl: true });
      },
      error: (e: HttpErrorResponse) => {
        this.logging = null;
        this.error = this.message(e, 'fl.errSave');
      },
    });
  }

  private message(e: HttpErrorResponse, fallback: string): string {
    if (e.status === 402 || e.status === 403) return '';
    if (e.status === 0) return this.i18n.t('fl.errOffline');
    if (e.status === 422) return this.i18n.t('order.notMenu');
    if (e.status === 429) return this.i18n.t('order.errLimit');
    return this.i18n.t(fallback);
  }
}
