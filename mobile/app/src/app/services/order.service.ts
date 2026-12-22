import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import { EditableItem, FoodEntry, FoodLogService, MealSlot, editable } from './food-log.service';
import { localDateString } from './progress.service';

export type Change = 'half_staple' | 'half_sauce' | 'half_dish' | 'two';
export type Verdict = 'fit' | 'light' | 'over' | 'low_protein';

/** What is left for one meal. tight: the day is all but used up; no_plan: nothing to order for. */
export interface OrderBudget {
  status: 'ok' | 'tight' | 'no_plan';
  slot: MealSlot;
  kcal: number | null;
  proteinG: number | null;
  dayKcal: number | null;
  eatenKcal: number | null;
  keptKcal: number | null;
  assumedEaten: MealSlot[];
  keptFor: MealSlot[];
  training: boolean;
}

export interface DishFood {
  food: string;
  zh?: string;
  role: 'staple' | 'protein' | 'veg' | 'sauce' | 'oil' | 'other';
  grams: number;
  kcal: number;
  proteinG: number;
  carbG: number;
  fatG: number;
  source: 'table' | 'estimate';
}

export interface Dish {
  name: string;
  price?: string;
  type: 'main' | 'side' | 'drink' | 'dessert';
  allergens: string[];
  basis: 'printed' | 'estimate';
  kcal: number;
  proteinG: number;
  carbG: number;
  fatG: number;
  kcalLow: number | null;
  kcalHigh: number | null;
  foods: DishFood[];
}

export interface Menu {
  isMenu: boolean;
  /** The dishes are what such a place usually sells, not what this one does. */
  typical: boolean;
  dishes: Dish[];
  unread: string[];
}

export interface Pick {
  dish: number;
  changes: Change[];
  /** A side to add, by index, or null. */
  with: number | null;
  items: DishFood[];
  kcal: number;
  proteinG: number;
  carbG: number;
  fatG: number;
  verdict: Verdict;
}

export interface Choice {
  budget: OrderBudget;
  picks: Pick[];
  others: { dish: number; verdict: Verdict }[];
  blocked: { dish: number; allergens: string[]; avoid: string[] }[];
  allergies: string[];
}

export const MAX_DISHES = 120;

/** Another page of the menu added to what was read before, without the dishes already there. */
export function mergeDishes(before: Dish[], more: Dish[]): Dish[] {
  const names = new Set(before.map(d => d.name.toLowerCase()));
  return [...before, ...more.filter(d => !names.has(d.name.toLowerCase()))].slice(0, MAX_DISHES);
}

/** Where the calories of a pick likely are; null when the menu prints them for the dish as it comes. */
export function pickRange(pick: Pick, dishes: Dish[]): { low: number; high: number } | null {
  const parts = [dishes[pick.dish], ...(pick.with === null ? [] : [dishes[pick.with]])];
  const estimated = parts.find(d => d.kcalLow && d.kcalHigh && d.kcal);
  if (!estimated || (!pick.changes.length && parts.every(d => d.basis === 'printed'))) return null;
  const round = (n: number) => Math.round(n / 10) * 10;
  return {
    low: round((pick.kcal * estimated.kcalLow!) / estimated.kcal),
    high: round((pick.kcal * estimated.kcalHigh!) / estimated.kcal),
  };
}

/** A pick as food log items: the main's ingredients, and the side as one line. */
export function pickItems(pick: Pick, dishes: Dish[], zh: boolean): EditableItem[] {
  const side = pick.with === null ? null : dishes[pick.with];
  const own = side ? pick.items.slice(0, pick.items.length - side.foods.length) : pick.items;
  const grams = (g: number) => (g >= 0.1 && g <= 2000 ? g : null);
  const items = own.map(f =>
    editable({ name: (zh && f.zh) || f.food, grams: grams(f.grams), kcal: f.kcal, proteinG: f.proteinG, carbG: f.carbG, fatG: f.fatG, source: 'estimate' })
  );
  if (side) {
    items.push(
      editable({
        name: side.name.slice(0, 60),
        grams: grams(side.foods.reduce((s, f) => s + f.grams, 0)),
        kcal: side.kcal,
        proteinG: side.proteinG,
        carbG: side.carbG,
        fatG: side.fatG,
        source: 'estimate',
      })
    );
  }
  return items;
}

/** Ordering out: what is left for a meal, reading a menu, picking from it and logging the pick. */
@Injectable({ providedIn: 'root' })
export class OrderService {
  private readonly endpoint = `${environment.apiUrl}/order`;

  constructor(private http: HttpClient, private food: FoodLogService) {}

  budget(slot: MealSlot): Observable<OrderBudget> {
    return this.http.get<OrderBudget>(`${this.endpoint}/budget`, { params: { date: localDateString(), slot } });
  }

  read(input: { image?: string; text?: string }): Observable<Menu> {
    return this.http.post<Menu>(`${this.endpoint}/read`, input);
  }

  choose(slot: MealSlot, dishes: Dish[]): Observable<Choice> {
    return this.http.post<Choice>(`${this.endpoint}/choose`, { localDate: localDateString(), slot, dishes });
  }

  log(slot: MealSlot, title: string, items: EditableItem[]): Observable<FoodEntry> {
    return this.food.save({ slot, source: 'MENU', title, items, fromTable: null });
  }
}
