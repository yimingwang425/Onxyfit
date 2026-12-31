import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, map, shareReplay } from 'rxjs';

/** A food to log, with its numbers per 100 g. */
export interface PickFood {
  name: string;
  /** Its name in the nutrition table; null for a food the table lacks. */
  match: string | null;
  source: 'table' | 'estimate' | 'user';
  kcal: number;
  proteinG: number;
  carbG: number;
  fatG: number;
  /** The weight it was last logged at. */
  grams?: number;
}

interface TableFood {
  en: string;
  zh: string[];
  kcal: number;
  proteinG: number;
  carbG: number;
  fatG: number;
}

type Row = [string, string, number, number, number, number];

/**
 * How well a name answers what was typed: 0 is best, null is not at all. English matches from the start
 * of a word ("egg" is not in "veggie"). In Chinese the kind of food comes last, so for 蛋, 鸡蛋 (an egg)
 * goes before 蛋糕 (a cake).
 */
function rank(name: string, query: string): number | null {
  if (name === query) return 0;
  if (/[\u3400-\u9fff]/.test(query)) {
    if (name.endsWith(query)) return 1;
    if (name.startsWith(query)) return 2;
    return name.includes(query) ? 3 : null;
  }
  if (name.startsWith(query)) return 1;
  const words = query.split(/\s+/);
  return words.every((w) => (' ' + name).includes(' ' + w)) ? 2 : null;
}

/**
 * A starting weight for a food nobody has weighed yet: a spoonful of oil, a handful of nuts, 100 g of
 * most things. The app says it is only a start.
 */
export function startingGrams(food: PickFood): number {
  if (food.grams) return food.grams;
  return food.kcal >= 700 ? 10 : food.kcal >= 350 ? 30 : 100;
}

/**
 * The nutrition table (550 foods, with Chinese names), searched on the phone. The file is a copy made
 * by ml-service/export_foods.py; only its first use loads it.
 */
export class FoodTable {
  private readonly foods: TableFood[];
  private readonly byName = new Map<string, TableFood>();

  constructor(rows: Row[]) {
    this.foods = rows.map(([en, zh, kcal, proteinG, carbG, fatG]) => ({ en, zh: zh.split('|'), kcal, proteinG, carbG, fatG }));
    this.foods.forEach((f) => this.byName.set(f.en, f));
  }

  /** The food with this name in the table, named in the app's language. */
  get(match: string | null | undefined, lang: 'zh' | 'en'): PickFood | null {
    const f = match ? this.byName.get(match.toLowerCase()) : undefined;
    return f ? this.pick(f, lang) : null;
  }

  /** Foods whose English or Chinese name has what was typed, best first; shorter names win a tie. */
  search(text: string, lang: 'zh' | 'en', most = 8): PickFood[] {
    const query = text.trim().toLowerCase();
    if (!query) return [];
    return this.foods
      .map((f) => {
        const hits = [f.en, ...f.zh].map((n) => ({ r: rank(n, query), size: n.length })).filter((h): h is { r: number; size: number } => h.r !== null);
        return { f, best: hits.sort((a, b) => a.r - b.r || a.size - b.size)[0] };
      })
      .filter((x) => !!x.best)
      .sort((a, b) => a.best.r - b.best.r || a.best.size - b.best.size)
      .slice(0, most)
      .map((x) => this.pick(x.f, lang));
  }

  private pick(f: TableFood, lang: 'zh' | 'en'): PickFood {
    const name = lang === 'zh' ? f.zh[0] : f.en.charAt(0).toUpperCase() + f.en.slice(1);
    return { name, match: f.en, source: 'table', kcal: f.kcal, proteinG: f.proteinG, carbG: f.carbG, fatG: f.fatG };
  }
}

@Injectable({ providedIn: 'root' })
export class FoodTableService {
  private table$?: Observable<FoodTable>;

  constructor(private http: HttpClient) {}

  load(): Observable<FoodTable> {
    this.table$ ??= this.http.get<Row[]>('assets/foods.json').pipe(map((rows) => new FoodTable(rows)), shareReplay(1));
    return this.table$;
  }
}
