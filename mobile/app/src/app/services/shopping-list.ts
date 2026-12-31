/** What a planned food puts on the shopping list (from the meal service's food table). */
export interface PlanFoodBuy {
  food: string;
  zh?: string;
  aisle: string;
  grams: number;
  /** Grams per piece, for foods bought by the piece (eggs, slices). */
  piece?: number;
  unit?: string;
}

export interface ShoppingItem {
  key: string;
  name: string;
  amount: string;
  grams: number;
}

export interface ShoppingAisle {
  aisle: string;
  items: ShoppingItem[];
}

export interface ShoppingList {
  aisles: ShoppingAisle[];
  /** Ingredient lines of meals planned before foods were structured, listed as written. */
  unstructured: string[];
  meals: number;
}

const SLOTS = ['breakfast', 'lunch', 'dinner', 'snack'];

/** The order of a typical shop, so the list can be walked once. */
const AISLE_ORDER = [
  'produce', 'bakery', 'meat and poultry', 'fish and seafood', 'dairy and eggs', 'tofu and plant protein',
  'grains, pasta and rice', 'canned and jarred', 'dry goods and baking', 'nuts, seeds and dried fruit',
  'oils, sauces and condiments', 'spices', 'frozen', 'snacks and sweets', 'drinks',
];

/** "1.2 kg", "350 g", "6 large (300 g)". */
/** "slice" → "slices"; sizes ("large") and abbreviations ("lb") stay as they are. */
export function plural(unit: string, n: number): string {
  if (n === 1 || /^(large|medium|small|whole|lb|oz)$/.test(unit)) return unit;
  if (/(s|x|ch|sh)$/.test(unit)) return unit + 'es';
  if (/[^aeiou]y$/.test(unit)) return unit.slice(0, -1) + 'ies';
  return unit + 's';
}

/** Chinese measure words for the units foods are bought by; anything else is counted as 个. */
const ZH_UNITS: Record<string, string> = { slice: '片', slices: '片', sheets: '张', tortilla: '张', leaf: '片', leaves: '片', fillet: '块', piece: '块', bar: '根' };

export function formatAmount(grams: number, piece?: number, unit?: string, lang: 'en' | 'zh' = 'en'): string {
  if (piece && piece > 0) {
    const n = Math.max(1, Math.ceil(grams / piece - 0.15));
    if (lang === 'zh') return `${n} ${ZH_UNITS[unit ?? ''] ?? '个'}（${Math.round(n * piece)} g）`;
    return `${n}${unit ? ' ' + plural(unit, n) : ''} (${Math.round(n * piece)} g)`;
  }
  if (grams >= 1000) return `${(Math.round(grams / 100) / 10).toFixed(1)} kg`;
  if (grams >= 100) return `${Math.round(grams / 10) * 10} g`;
  return `${Math.max(1, Math.round(grams))} g`;
}

/**
 * The shopping list for `days` days of the plan from `fromDow` (0 = Sunday), wrapping round the
 * week: the plan's meals repeat each week. A lunch that is the previous dinner's leftovers is
 * bought with that dinner: so today's leftover lunch is left out (it was cooked yesterday) and
 * the last dinner's leftovers for the day after are counted (it is cooked double).
 */
export function buildShoppingList(week: any, fromDow: number, days: number, lang: 'en' | 'zh' = 'en'): ShoppingList {
  const totals = new Map<string, { buy: PlanFoodBuy; grams: number }>();
  const unstructured = new Set<string>();
  let meals = 0;
  if (!week || typeof week !== 'object') {
    return { aisles: [], unstructured: [], meals: 0 };
  }
  const dayAt = (d: number) => week[String((((fromDow + d) % 7) + 7) % 7)];
  const isLeftovers = (d: number) => !!dayAt(d)?.lunch && dayAt(d).lunch.name === dayAt(d - 1)?.dinner?.name;
  const toCount: any[] = [];
  for (let d = 0; d < days; d++) {
    const day = dayAt(d);
    if (!day) continue;
    for (const slot of SLOTS) {
      // today's leftovers were cooked yesterday
      if (slot === 'lunch' && d === 0 && isLeftovers(0)) continue;
      if (day[slot]) toCount.push(day[slot]);
    }
  }
  if (days > 0 && isLeftovers(days)) toCount.push(dayAt(days).lunch);
  for (const meal of toCount) {
    meals++;
    const foods: any[] = Array.isArray(meal.foods) ? meal.foods : [];
    if (foods.length === 0) {
      (Array.isArray(meal.ingredients) ? meal.ingredients : []).forEach((line: any) => unstructured.add(String(line)));
      continue;
    }
    for (const f of foods) {
      const buy: PlanFoodBuy | undefined = f?.buy;
      if (!buy?.food || !(buy.grams > 0)) continue;
      const current = totals.get(buy.food);
      totals.set(buy.food, { buy, grams: (current?.grams ?? 0) + buy.grams });
    }
  }
  const byAisle = new Map<string, ShoppingItem[]>();
  for (const [name, { buy, grams }] of totals) {
    const aisle = buy.aisle || 'other';
    const items = byAisle.get(aisle) ?? [];
    // the English name stays the key, so what was ticked survives a change of language
    const shown = lang === 'zh' && buy.zh ? buy.zh : name;
    items.push({ key: name, name: shown, grams, amount: formatAmount(grams, buy.piece, buy.unit, lang) });
    byAisle.set(aisle, items);
  }
  const rank = (a: string) => (AISLE_ORDER.indexOf(a) === -1 ? AISLE_ORDER.length : AISLE_ORDER.indexOf(a));
  const aisles = [...byAisle.entries()]
    .sort(([a], [b]) => rank(a) - rank(b))
    .map(([aisle, items]) => ({ aisle, items: items.sort((x, y) => x.name.localeCompare(y.name, lang === 'zh' ? 'zh-CN' : 'en')) }));
  return { aisles, unstructured: [...unstructured], meals };
}
