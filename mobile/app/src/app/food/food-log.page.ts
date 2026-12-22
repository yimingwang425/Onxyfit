import { Component, ElementRef, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { HttpErrorResponse } from '@angular/common/http';
import {
  IonHeader, IonToolbar, IonTitle, IonContent, IonButtons, IonBackButton, IonSpinner, IonIcon
} from '@ionic/angular/standalone';
import { addIcons } from 'ionicons';
import {
  cameraOutline, createOutline, trashOutline, calendarOutline, chatbubbleEllipsesOutline, closeOutline, checkmarkOutline,
  removeCircleOutline, swapVerticalOutline, receiptOutline, repeatOutline
} from 'ionicons/icons';
import {
  EditableItem, FoodDay, FoodDraft, FoodEntry, FoodLogService, MealSlot, RepairProposal, SLOTS, UsualMeal,
  editable, fromPick, photoToJpegBase64, repairChanges, shareFromTable, slotForNow, sumItems, swapFood, usualFor, withGrams
} from '../services/food-log.service';
import { FoodTable, FoodTableService, PickFood, startingGrams } from '../services/food-table';
import { PlanService } from '../services/plan.service';
import { I18n, TPipe } from '../i18n/i18n.service';
import { MealNamePipe } from '../i18n/meal-text';
import { ArcComponent } from '../components/arc/arc.component';
import { FoodPickerComponent } from './food-picker.component';

interface PlannedMeal {
  name: string;
  name_zh?: string;
  calories: number;
}

const SOURCE_ICONS: Record<FoodEntry['source'], string> = {
  PHOTO: 'camera-outline',
  TEXT: 'create-outline',
  PLAN: 'calendar-outline',
  COACH: 'chatbubble-ellipses-outline',
  MENU: 'receipt-outline',
  USUAL: 'repeat-outline',
  SKIPPED: 'remove-circle-outline',
};

/** From this hour, the page offers to log the rest of the day's planned meals in one tap. */
const EVENING_HOUR = 17;
/** The most foods one entry holds. */
const MAX_ITEMS = 12;

/**
 * Log what was eaten today: from a photo, a few words, or the plan's meal in one tap. A photo or a
 * description becomes a draft that the user checks: every weight can be changed and the numbers
 * follow. Nothing is saved until they save it, and the photo itself is never kept.
 */
@Component({
  selector: 'app-food-log',
  standalone: true,
  templateUrl: 'food-log.page.html',
  styleUrls: ['food-log.page.scss'],
  imports: [CommonModule, FormsModule, RouterLink, ArcComponent, FoodPickerComponent, TPipe, MealNamePipe, IonHeader, IonToolbar, IonTitle, IonContent, IonButtons, IonBackButton, IonSpinner, IonIcon],
})
export class FoodLogPage {
  @ViewChild('photoInput') photoInput?: ElementRef<HTMLInputElement>;

  readonly slots = SLOTS;
  slot: MealSlot = slotForNow();

  day: FoodDay | null = null;
  loadingDay = false;
  dayFailed = false;

  /** Today's planned meals by slot, when the device has a plan. */
  planned: Partial<Record<MealSlot, PlannedMeal>> = {};
  loggingPlanned = false;

  /** Meals the user has logged more than once. */
  usual: UsualMeal[] = [];

  describing = false;
  text = '';

  reading = false;
  draft: FoodDraft | null = null;
  draftSource: 'PHOTO' | 'TEXT' | 'USUAL' = 'TEXT';
  items: EditableItem[] = [];
  /** A local preview of the photo being read; it is not uploaded anywhere but to be read. */
  preview: string | null = null;
  /** The food picker is open: for the item at this place, or to add one. */
  picking: number | 'add' | null = null;
  private table: FoodTable | null = null;
  saving = false;
  deleting: number | null = null;

  error: string | null = null;
  done: string | null = null;

  /** Plan repair: how the rest of today would change after it went off plan. */
  repair: RepairProposal | null = null;
  repairBusy = false;
  /** Set once the user applied a repair, so it can be undone. */
  repaired = false;
  loggingRest = false;

  constructor(
    private food: FoodLogService,
    private tables: FoodTableService,
    private plans: PlanService,
    private route: ActivatedRoute,
    private router: Router,
    private i18n: I18n,
  ) {
    addIcons({
      cameraOutline, createOutline, trashOutline, calendarOutline, chatbubbleEllipsesOutline, closeOutline, checkmarkOutline,
      removeCircleOutline, swapVerticalOutline, receiptOutline, repeatOutline,
    });
  }

  ionViewWillEnter() {
    const slot = this.route.snapshot.queryParamMap.get('slot');
    if (slot && SLOTS.some((s) => s.value === slot)) {
      this.slot = slot as MealSlot;
    }
    this.loadDay();
    this.loadPlanned();
    this.loadUsual();
    if (this.route.snapshot.queryParamMap.get('logged')) {
      // back from ordering: the pick is saved, so see whether the rest of today should change
      this.router.navigate([], { queryParams: { logged: null }, queryParamsHandling: 'merge', replaceUrl: true });
      this.flash(this.i18n.t('order.logged'));
      this.checkRepair();
    }
  }

  ionViewWillLeave() {
    this.clearPreview();
  }

  // ------------------------------------------------------------------ today

  loadDay() {
    this.loadingDay = !this.day;
    this.dayFailed = false;
    this.food.day().subscribe({
      next: (day) => {
        this.day = day;
        this.loadingDay = false;
      },
      error: () => {
        this.loadingDay = false;
        this.dayFailed = true;
      },
    });
  }

  private loadPlanned() {
    // Never generates a plan: only reads the one the user has
    this.plans.syncFromServer().subscribe({
      next: (plan) => {
        this.planned = {};
        if (!plan?.mealPlanJson) return;
        try {
          const meals = JSON.parse(plan.mealPlanJson)?.[String(new Date().getDay())];
          for (const s of SLOTS) {
            const m = meals?.[s.value];
            if (m?.name && typeof m.calories === 'number') {
              this.planned[s.value] = { name: m.name, name_zh: m.name_zh, calories: Math.round(m.calories) };
            }
          }
        } catch {
          // a plan without readable meals: the one-tap option is just not offered
        }
      },
    });
  }

  private loadUsual() {
    this.food.usual().subscribe({
      next: (meals) => (this.usual = meals),
      error: () => (this.usual = []), // only a shortcut: the page works without it
    });
  }

  get usualForSlot(): UsualMeal[] {
    return usualFor(this.usual, this.slot);
  }

  /** Open a usual meal to check, with the weights of the last time. No photo and no model. */
  pickUsual(meal: UsualMeal) {
    this.discard();
    this.error = null;
    this.describing = false;
    this.draftSource = 'USUAL';
    this.draft = { isFood: true, items: meal.items, totals: null, fromTable: meal.fromTable, note: '' };
    this.items = meal.items.map(editable);
  }

  get plannedForSlot(): PlannedMeal | null {
    return this.planned[this.slot] ?? null;
  }

  get alreadyLoggedPlanned(): boolean {
    const meal = this.plannedForSlot;
    return !!meal && !!this.day?.entries.some((e) => e.source === 'PLAN' && e.slot === this.slot && (e.title === meal.name || e.title === meal.name_zh));
  }

  entriesOf(slot: MealSlot | null): FoodEntry[] {
    return (this.day?.entries ?? []).filter((e) => (e.slot ?? null) === slot);
  }

  get unslotted(): FoodEntry[] {
    return this.entriesOf(null);
  }

  icon(entry: FoodEntry): string {
    return SOURCE_ICONS[entry.source] ?? 'create-outline';
  }

  percent(eaten: number, target: number | undefined | null): number {
    if (!target || target <= 0) return 0;
    return Math.min(100, Math.round((eaten / target) * 100));
  }

  logPlanned() {
    this.error = null;
    this.loggingPlanned = true;
    this.food.logPlanned(this.slot).subscribe({
      next: (entry) => {
        this.loggingPlanned = false;
        this.flash(this.i18n.t('fl.flashLogged', { name: entry.title }));
        this.loadDay();
      },
      error: (e: HttpErrorResponse) => {
        this.loggingPlanned = false;
        this.error = this.message(e, 'fl.errLog');
      },
    });
  }

  /** The user skipped the planned meal: it stops counting as eaten as planned. */
  skip() {
    this.error = null;
    this.loggingPlanned = true;
    this.food.logSkipped(this.slot).subscribe({
      next: () => {
        this.loggingPlanned = false;
        this.flash(this.i18n.t('fl.flashSkipped', { slot: this.i18n.t('slot.' + this.slot) }));
        this.loadDay();
        this.checkRepair();
      },
      error: (e: HttpErrorResponse) => {
        this.loggingPlanned = false;
        this.error = this.message(e, 'fl.errSave');
      },
    });
  }

  get skippedSlot(): boolean {
    return !!this.day?.entries.some((e) => e.source === 'SKIPPED' && e.slot === this.slot);
  }

  /** Planned meals of today with nothing logged in their slot. */
  get unloggedPlanned(): MealSlot[] {
    return SLOTS.map((s) => s.value).filter((s) => this.planned[s] && !this.entriesOf(s).length);
  }

  /** In the evening, once something is logged: log the rest as planned in one tap. */
  get offerRest(): boolean {
    return new Date().getHours() >= EVENING_HOUR && !!this.day?.entries.length && this.unloggedPlanned.length > 0;
  }

  logRest() {
    this.loggingRest = true;
    this.error = null;
    this.food.logRest().subscribe({
      next: (entries) => {
        this.loggingRest = false;
        this.flash(this.i18n.t(entries.length === 1 ? 'fl.flashOne' : 'fl.flashMany', { n: entries.length }));
        this.repair = null;
        this.loadDay();
      },
      error: (e: HttpErrorResponse) => {
        this.loggingRest = false;
        this.error = this.message(e, 'fl.errLogMany');
      },
    });
  }

  /** After something off plan was logged: see whether the rest of today should change. */
  checkRepair() {
    this.repaired = false;
    this.food.repairPreview().subscribe({
      next: (p) => (this.repair = repairChanges(p) ? p : null),
      error: () => (this.repair = null),
    });
  }

  get repairSlots(): MealSlot[] {
    return SLOTS.map((s) => s.value).filter((s) => this.repair?.meals?.[s]);
  }

  applyRepair() {
    this.repairBusy = true;
    this.food.repairApply().subscribe({
      next: (r) => {
        this.repairBusy = false;
        this.repaired = true;
        if (r.plan) this.plans.adopt(r.plan);
        this.loadPlanned();
      },
      error: (e: HttpErrorResponse) => {
        this.repairBusy = false;
        // a Pro feature: the paywall opens, and the proposal stays for when they come back
        if (e.status === 402) return;
        this.repair = null;
        this.error = this.message(e, 'fl.errAdjust');
      },
    });
  }

  undoRepair() {
    this.repairBusy = true;
    this.food.repairUndo().subscribe({
      next: (plan) => {
        this.repairBusy = false;
        this.repair = null;
        this.repaired = false;
        if (plan) this.plans.adopt(plan);
        this.loadPlanned();
        this.flash(this.i18n.t('fl.flashUndone'));
      },
      error: () => {
        this.repairBusy = false;
        this.error = this.i18n.t('fl.errUndo');
      },
    });
  }

  dismissRepair() {
    this.repair = null;
  }

  remove(entry: FoodEntry) {
    this.deleting = entry.id;
    this.food.delete(entry.id).subscribe({
      next: () => {
        this.deleting = null;
        this.loadDay();
      },
      error: () => {
        this.deleting = null;
        this.error = this.i18n.t('fl.errDelete');
      },
    });
  }

  // ------------------------------------------------------------------ reading a photo or words

  pickPhoto() {
    this.error = null;
    this.photoInput?.nativeElement.click();
  }

  async onPhoto(event: Event) {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = '';
    if (!file) return;
    this.discard();
    this.reading = true;
    this.draftSource = 'PHOTO';
    try {
      const image = await photoToJpegBase64(file);
      this.preview = 'data:image/jpeg;base64,' + image;
      this.read({ image });
    } catch {
      this.reading = false;
      this.error = this.i18n.t('fl.errFile');
    }
  }

  readText() {
    const text = this.text.trim();
    if (!text) return;
    this.discard();
    this.reading = true;
    this.draftSource = 'TEXT';
    this.read({ text });
  }

  private read(input: { image?: string; text?: string }) {
    this.error = null;
    this.food.estimate(input).subscribe({
      next: (draft) => {
        this.reading = false;
        this.draft = draft;
        this.items = draft.isFood ? draft.items.map(editable) : [];
        if (this.items.some((i) => i.swap)) {
          this.tables.load().subscribe({ next: (t) => (this.table = t), error: () => {} });
        }
      },
      error: (e: HttpErrorResponse) => {
        this.reading = false;
        this.clearPreview();
        this.error = this.message(e, 'fl.errRead');
      },
    });
  }

  setGrams(index: number, value: number | string) {
    const grams = Number(value);
    if (!(grams > 0) || grams > 2000) return;
    this.items[index] = { ...withGrams(this.items[index], grams), assumed: undefined };
  }

  /** Quick portion change: a half, or half as much again. */
  scale(index: number, factor: number) {
    const item = this.items[index];
    if (item.grams) {
      this.setGrams(index, Math.min(2000, Math.max(1, item.grams * factor)));
    }
  }

  /** Whether the weight shown comes from the user's own corrections rather than the photo. */
  personal(item: EditableItem): boolean {
    return !!item.learnedFrom && !!item.modelGrams && item.grams === item.estimatedGrams;
  }

  /** The photo that was read, for a second look at it. */
  get photo(): string | null {
    return this.draftSource === 'PHOTO' ? this.preview?.split(',')[1] ?? null : null;
  }

  /** The item the picker is open for; null while adding one. */
  get pickingItem(): EditableItem | null {
    return typeof this.picking === 'number' ? this.items[this.picking] : null;
  }

  get pickingOthers(): EditableItem[] {
    return this.items.filter((_, i) => i !== this.picking);
  }

  onPicked(foods: PickFood[]) {
    const at = this.picking;
    this.picking = null;
    if (typeof at === 'number') {
      this.swap(at, foods[0]);
      foods = foods.slice(1);
    }
    this.items.push(...foods.slice(0, MAX_ITEMS - this.items.length).map((f) => ({ ...fromPick(f, startingGrams(f)), assumed: !f.grams })));
  }

  swap(index: number, food: PickFood) {
    this.items[index] = swapFood(this.items[index], food);
  }

  undoSwap(index: number) {
    const item = this.items[index];
    if (item.original) this.items[index] = withGrams(item.original, item.grams ?? 100);
  }

  /** What this reading was changed to last time, in the app's language; none once it was changed. */
  offered(item: EditableItem): PickFood | null {
    if (!item.swap || item.original) return null;
    return this.table?.get(item.swap.match, this.i18n.lang()) ?? item.swap;
  }

  get canAdd(): boolean {
    return this.items.length < MAX_ITEMS;
  }

  removeItem(index: number) {
    this.items.splice(index, 1);
  }

  get totals() {
    return sumItems(this.items);
  }

  /**
   * The likely range for a photo, at the draft's current weights: the measured 0.5x-1.9x of the
   * estimate. Once the user has corrected a weight, the range no longer describes their numbers.
   */
  get range(): { low: number; high: number } | null {
    const t = this.draft?.totals;
    if (this.draftSource !== 'PHOTO' || !t?.kcalLow || !t?.kcalHigh || !t.kcal || this.edited) return null;
    const k = this.totals.kcal / t.kcal;
    return { low: Math.round(t.kcalLow * k), high: Math.round(t.kcalHigh * k) };
  }

  get edited(): boolean {
    return this.draft !== null && (
      this.items.length !== this.draft.items.length ||
      this.items.some((i) => !!i.original || i.estimatedGrams === null) ||
      this.items.some((i) => i.estimatedGrams !== null && Math.abs((i.grams ?? 0) - i.estimatedGrams) > 0.05)
    );
  }

  save() {
    if (!this.draft || this.items.length === 0) return;
    this.saving = true;
    this.error = null;
    this.food.save({
      slot: this.slot,
      source: this.draftSource,
      items: this.items,
      fromTable: shareFromTable(this.items),
    }).subscribe({
      next: (entry) => {
        this.saving = false;
        this.flash(this.i18n.t('fl.flashSaved', { name: entry.title, kcal: entry.kcal }));
        this.discard();
        this.text = '';
        this.describing = false;
        this.loadDay();
        this.loadUsual();
        this.checkRepair();
      },
      error: (e: HttpErrorResponse) => {
        this.saving = false;
        this.error = this.message(e, 'fl.errSave');
      },
    });
  }

  discard() {
    this.picking = null;
    this.draft = null;
    this.items = [];
    this.clearPreview();
  }

  private clearPreview() {
    this.preview = null;
  }

  private flash(text: string) {
    this.done = text;
    setTimeout(() => {
      if (this.done === text) this.done = null;
    }, 3500);
  }

  /** What went wrong, in the app's language; the server's own explanation is English, so only English users see it. */
  private message(e: HttpErrorResponse, fallbackKey: string): string {
    if (e.status === 0) return this.i18n.t('fl.errOffline');
    const reason = e.error?.detail || e.error?.reason || e.error?.message || e.error?.title;
    if (
      this.i18n.lang() === 'en' &&
      [400, 404, 409, 413, 422, 429].includes(e.status) &&
      typeof reason === 'string' &&
      reason.length < 160 &&
      !reason.startsWith('error.')
    ) {
      return reason;
    }
    if (e.status === 413) return this.i18n.t('fl.errTooLarge');
    if (e.status === 429) return this.i18n.t('fl.errLimit');
    return this.i18n.t(fallbackKey);
  }

  /** "Breakfast and lunch" / "早餐、午餐". */
  slotList(slots: string[]): string {
    const names = slots.map(s => this.i18n.t('slot.' + s));
    if (this.i18n.lang() === 'zh') return names.join('、');
    const list = names.length > 1 ? names.slice(0, -1).join(', ') + ' and ' + names[names.length - 1].toLowerCase() : names.join('');
    return list;
  }
}
