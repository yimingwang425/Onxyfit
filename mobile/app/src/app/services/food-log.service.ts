import { Injectable } from '@angular/core';
import { langFor } from '../i18n/i18n.service';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import { PickFood } from './food-table';
import { localDateString } from './progress.service';

export type MealSlot = 'breakfast' | 'lunch' | 'dinner' | 'snack';

export const SLOTS: { value: MealSlot; label: string }[] = [
  { value: 'breakfast', label: 'Breakfast' },
  { value: 'lunch', label: 'Lunch' },
  { value: 'dinner', label: 'Dinner' },
  { value: 'snack', label: 'Snack' },
];

/** One food in a draft or a saved entry. Calories and macros are for the item's weight. */
export interface FoodItem {
  name: string;
  grams: number | null;
  kcal: number;
  proteinG: number;
  carbG: number;
  fatG: number;
  /** table: from the nutrition table; estimate: the model's own numbers; plan: the plan's meal; user: typed in. */
  source: 'table' | 'estimate' | 'plan' | 'user';
  confidence?: 'high' | 'medium' | 'low';
  /** The food's name in the nutrition table, when it has one. */
  match?: string | null;
  /** Photos only: the weight read from the photo, before this user's own portions were applied. */
  modelGrams?: number;
  /** How many of the user's corrections the suggested weight rests on, when it was adjusted. */
  learnedFrom?: number;
  /** What this user last changed this reading to, to offer again. */
  swap?: PickFood;
  /** What the photo was read as, when the user said it was this food instead. */
  readAs?: string;
}

/** A meal the user has logged more than once, with the weights of the last time. */
export interface UsualMeal {
  title: string;
  slot: MealSlot | null;
  times: number;
  kcal: number;
  proteinG: number;
  fromTable: number | null;
  items: FoodItem[];
}

/** The usual meals to offer for a meal of the day: its own first, then the rest, most often first. */
export function usualFor(meals: UsualMeal[], slot: MealSlot, most = 3): UsualMeal[] {
  return [...meals.filter((m) => m.slot === slot), ...meals.filter((m) => m.slot !== slot)].slice(0, most);
}

export interface FoodTotals {
  kcal: number;
  proteinG: number;
  carbG: number;
  fatG: number;
  /** Only for a photo: where the true calories likely are (about 8 in 10 meals, measured on unseen dishes). */
  kcalLow?: number | null;
  kcalHigh?: number | null;
}

/** What the server read from a photo or a description, for the user to check before saving. */
export interface FoodDraft {
  isFood: boolean;
  items: FoodItem[];
  totals: FoodTotals | null;
  fromTable: number | null;
  note: string;
}

export interface FoodEntry {
  id: number;
  date: string;
  slot: MealSlot | null;
  title: string;
  /** SKIPPED: the user skipped this meal, so it does not count as eaten as planned. */
  source: 'PHOTO' | 'TEXT' | 'PLAN' | 'COACH' | 'MENU' | 'USUAL' | 'SKIPPED';
  kcal: number;
  proteinG: number;
  carbG: number;
  fatG: number;
  items: FoodItem[];
  createdAt: string;
}

export interface FoodDay {
  date: string;
  entries: FoodEntry[];
  eaten: FoodTotals;
  /** The plan's targets for the day; null without a plan. They follow whether the user trains today. */
  target: FoodTotals | null;
  /** Whether the targets are a training day's. */
  training?: boolean;
  /** planned, skipped (not training on a planned day) or extra (trained on a rest day). */
  dayReason?: 'planned' | 'skipped' | 'extra';
}

/** An item being edited: its numbers follow its weight, from the per-gram values it was read with. */
export interface EditableItem extends FoodItem {
  /** The weight first suggested, to measure how far estimates are from what people correct them to. */
  estimatedGrams: number | null;
  perGram: { kcal: number; proteinG: number; carbG: number; fatG: number } | null;
  /** Its weight is only a starting value, until the user sets one. */
  assumed?: boolean;
  /** The item as it was read, kept while another food stands in its place. */
  original?: EditableItem;
}

/** A food picked by the user, at a weight. */
export function fromPick(food: PickFood, grams: number): EditableItem {
  const item: EditableItem = {
    name: food.name, match: food.match, source: food.source, grams, kcal: 0, proteinG: 0, carbG: 0, fatG: 0, estimatedGrams: null,
    perGram: { kcal: food.kcal / 100, proteinG: food.proteinG / 100, carbG: food.carbG / 100, fatG: food.fatG / 100 },
  };
  return withGrams(item, grams);
}

/**
 * Another food in place of one that was read wrong, at the same weight. Picking the food it was read
 * as puts the reading back. Only a photo's reading is remembered as a mistake (readAs).
 */
export function swapFood(item: EditableItem, food: PickFood): EditableItem {
  const original = item.original ?? item;
  const grams = item.grams ?? 100;
  if (food.match && food.match === original.match) {
    return withGrams(original, grams);
  }
  return {
    ...fromPick(food, grams),
    estimatedGrams: item.estimatedGrams,
    readAs: original.modelGrams ? original.match ?? original.name : undefined,
    original,
  };
}

/** How much of the calories comes from the nutrition table, 0 to 1. */
export function shareFromTable(items: FoodItem[]): number | null {
  const all = items.reduce((s, i) => s + i.kcal, 0);
  return all > 0 ? Math.round((items.filter((i) => i.source === 'table').reduce((s, i) => s + i.kcal, 0) / all) * 1000) / 1000 : null;
}

export function editable(item: FoodItem): EditableItem {
  const g = item.grams && item.grams > 0 ? item.grams : null;
  return {
    ...item,
    estimatedGrams: g,
    perGram: g ? { kcal: item.kcal / g, proteinG: item.proteinG / g, carbG: item.carbG / g, fatG: item.fatG / g } : null,
  };
}

/** The item at a new weight; calories and macros scale with it. */
export function withGrams(item: EditableItem, grams: number): EditableItem {
  if (!item.perGram || !(grams > 0)) {
    return item;
  }
  const round1 = (n: number) => Math.round(n * 10) / 10;
  return {
    ...item,
    grams: grams < 10 ? round1(grams) : Math.round(grams),
    kcal: Math.round(item.perGram.kcal * grams),
    proteinG: round1(item.perGram.proteinG * grams),
    carbG: round1(item.perGram.carbG * grams),
    fatG: round1(item.perGram.fatG * grams),
  };
}

export function sumItems(items: FoodItem[]): FoodTotals {
  const round1 = (n: number) => Math.round(n * 10) / 10;
  return {
    kcal: items.reduce((s, i) => s + i.kcal, 0),
    proteinG: round1(items.reduce((s, i) => s + i.proteinG, 0)),
    carbG: round1(items.reduce((s, i) => s + i.carbG, 0)),
    fatG: round1(items.reduce((s, i) => s + i.fatG, 0)),
  };
}

/** The usual meal for this time of day. */
export function slotForNow(date: Date = new Date()): MealSlot {
  const h = date.getHours();
  if (h < 11) return 'breakfast';
  if (h < 15) return 'lunch';
  if (h >= 17 && h < 22) return 'dinner';
  return 'snack';
}

/** The language food names should come back in: the app's, Chinese or English. */
export function foodLang(): 'zh' | 'en' {
  const chosen = localStorage.getItem('lang');
  if (chosen === 'zh' || chosen === 'en') return chosen;
  return langFor(navigator.languages?.length ? navigator.languages : [navigator.language]);
}

/**
 * A photo as base64 JPEG, at most 1024 px on its longer side: enough to see the food, and small
 * enough to send quickly. The photo itself is never stored.
 */
export function photoToJpegBase64(file: Blob, maxSide = 1024, quality = 0.82): Promise<string> {
  return new Promise((resolve, reject) => {
    const url = URL.createObjectURL(file);
    const img = new Image();
    img.onload = () => {
      URL.revokeObjectURL(url);
      const scale = Math.min(1, maxSide / Math.max(img.naturalWidth, img.naturalHeight));
      const canvas = document.createElement('canvas');
      canvas.width = Math.max(1, Math.round(img.naturalWidth * scale));
      canvas.height = Math.max(1, Math.round(img.naturalHeight * scale));
      const ctx = canvas.getContext('2d');
      if (!ctx) {
        reject(new Error('no canvas'));
        return;
      }
      ctx.drawImage(img, 0, 0, canvas.width, canvas.height);
      resolve(canvas.toDataURL('image/jpeg', quality).split(',')[1]);
    };
    img.onerror = () => {
      URL.revokeObjectURL(url);
      reject(new Error('not an image'));
    };
    img.src = url;
  });
}

/** A meal of the rest of today, rescaled by plan repair. */
export interface RepairMeal {
  name: string;
  calories: number;
  /** Its calories as planned. */
  before: number;
  macros: { p: number; c: number; f: number };
  ingredients: string[];
}

/**
 * How the rest of today would change after it went off plan. adjusted: today lands within 5% of
 * its target; partial: portions moved as far as they may; on_track / not_possible: nothing to do.
 */
export interface RepairProposal {
  status: 'adjusted' | 'partial' | 'on_track' | 'not_possible' | 'no_plan' | 'unavailable';
  date: string;
  day: { targetKcal?: number; eatenKcal?: number; plannedKcal?: number; adjustedKcal?: number };
  meals: Partial<Record<MealSlot, RepairMeal>>;
  /** Earlier planned meals with nothing logged, counted as eaten as planned. */
  assumedEaten: MealSlot[];
}

export function repairChanges(p: RepairProposal | null): boolean {
  return !!p && (p.status === 'adjusted' || p.status === 'partial') && Object.keys(p.meals ?? {}).length > 0;
}

@Injectable({ providedIn: 'root' })
export class FoodLogService {
  private readonly endpoint = `${environment.apiUrl}/food-log`;

  constructor(private http: HttpClient) {}

  /** Read a photo (base64 JPEG) and/or a description into a draft. */
  estimate(input: { image?: string; text?: string }): Observable<FoodDraft> {
    return this.http.post<FoodDraft>(`${this.endpoint}/estimate`, { ...input, lang: foodLang() });
  }

  save(entry: { slot: MealSlot | null; source: 'PHOTO' | 'TEXT' | 'MENU' | 'USUAL'; title?: string; items: EditableItem[]; fromTable: number | null }): Observable<FoodEntry> {
    const items = entry.items.map((i) => ({
      name: i.name,
      grams: i.grams,
      estimatedGrams: i.estimatedGrams,
      kcal: i.kcal,
      proteinG: i.proteinG,
      carbG: i.carbG,
      fatG: i.fatG,
      source: i.source,
      match: i.match,
      modelGrams: i.modelGrams,
      learnedFrom: i.learnedFrom,
      readAs: i.readAs,
    }));
    return this.http.post<FoodEntry>(this.endpoint, {
      localDate: localDateString(),
      slot: entry.slot,
      source: entry.source,
      title: entry.title,
      items,
      fromTable: entry.fromTable,
    });
  }

  /** What a wrongly read food in the photo may be instead: names in the nutrition table. */
  alternatives(image: string, wrong: string, others: string[]): Observable<string[]> {
    return this.http.post<string[]>(`${this.endpoint}/alternatives`, { image, wrong, others });
  }

  /** The foods this user logs most. */
  foods(): Observable<PickFood[]> {
    return this.http.get<PickFood[]>(`${this.endpoint}/foods`);
  }

  /** Meals logged more than once, most often first. */
  usual(): Observable<UsualMeal[]> {
    return this.http.get<UsualMeal[]>(`${this.endpoint}/usual`);
  }

  /** Log the plan's meal for a slot today, with the plan's own numbers. */
  logPlanned(slot: MealSlot): Observable<FoodEntry> {
    return this.http.post<FoodEntry>(`${this.endpoint}/planned`, { localDate: localDateString(), slot });
  }

  /** Log by exception: every planned meal of today with nothing logged, logged as planned. */
  logRest(): Observable<FoodEntry[]> {
    return this.http.post<FoodEntry[]>(`${this.endpoint}/planned/rest`, { localDate: localDateString() });
  }

  logSkipped(slot: MealSlot): Observable<FoodEntry> {
    return this.http.post<FoodEntry>(`${this.endpoint}/skipped`, { localDate: localDateString(), slot });
  }

  repairPreview(): Observable<RepairProposal> {
    return this.http.get<RepairProposal>(`${environment.apiUrl}/plan-repair`, { params: { date: localDateString() } });
  }

  repairApply(): Observable<{ proposal: RepairProposal; plan: any }> {
    return this.http.post<{ proposal: RepairProposal; plan: any }>(`${environment.apiUrl}/plan-repair/apply`, { localDate: localDateString() });
  }

  repairUndo(): Observable<any> {
    return this.http.post<any>(`${environment.apiUrl}/plan-repair/undo`, { localDate: localDateString() });
  }

  day(date: string = localDateString()): Observable<FoodDay> {
    return this.http.get<FoodDay>(this.endpoint, { params: { date } });
  }

  delete(id: number): Observable<void> {
    return this.http.delete<void>(`${this.endpoint}/${id}`);
  }
}
