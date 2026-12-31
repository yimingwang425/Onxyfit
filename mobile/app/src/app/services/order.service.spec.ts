import { Dish, DishFood, Pick, mergeDishes, pickItems, pickRange } from './order.service';

const food = (over: Partial<DishFood> = {}): DishFood => ({
  food: 'cooked rice', zh: '米饭', role: 'staple', grams: 200, kcal: 260, proteinG: 5, carbG: 57, fatG: 1, source: 'table', ...over,
});
const dish = (over: Partial<Dish> = {}): Dish => ({
  name: 'Beef rice', type: 'main', allergens: [], basis: 'estimate', kcal: 700, proteinG: 35, carbG: 80, fatG: 22, kcalLow: 600, kcalHigh: 850,
  foods: [food(), food({ food: 'beef', zh: '牛肉', role: 'protein', grams: 120, kcal: 440, proteinG: 30 })], ...over,
});
const pick = (over: Partial<Pick> = {}): Pick => ({
  dish: 0, changes: [], with: null, items: [], kcal: 700, proteinG: 35, carbG: 80, fatG: 22, verdict: 'fit', ...over,
});

describe('ordering', () => {
  it('adds a second page of the menu without repeating dishes', () => {
    const merged = mergeDishes([dish()], [dish({ name: 'BEEF RICE' }), dish({ name: 'Soup' })]);
    expect(merged.map(d => d.name)).toEqual(['Beef rice', 'Soup']);
  });

  it('gives a range for an estimate, scaled to the changes, and none for a printed figure', () => {
    expect(pickRange(pick(), [dish()])).toEqual({ low: 600, high: 850 });
    expect(pickRange(pick({ kcal: 350, changes: ['half_dish'] }), [dish()])).toEqual({ low: 300, high: 430 });
    expect(pickRange(pick(), [dish({ basis: 'printed', kcalLow: null, kcalHigh: null })])).toBeNull();
  });

  it('logs the ingredients of the dish and the added side as one item, in the app language', () => {
    const main = dish();
    const side = dish({ name: 'Tea egg', kcal: 75, proteinG: 6.5, foods: [food({ food: 'egg', zh: '鸡蛋', role: 'protein', grams: 50, kcal: 75 })] });
    const p = pick({ with: 1, items: [...main.foods, ...side.foods] });
    const items = pickItems(p, [main, side], true);
    expect(items.map(i => i.name)).toEqual(['米饭', '牛肉', 'Tea egg']);
    expect(items[2].grams).toBe(50);
    expect(items[2].kcal).toBe(75);
    expect(pickItems(p, [main, side], false)[0].name).toBe('cooked rice');
  });

  it('sends no weight the log would refuse', () => {
    const p = pick({ items: [food({ grams: 0 }), food({ grams: 2500 })] });
    expect(pickItems(p, [dish()], false).map(i => i.grams)).toEqual([null, null]);
  });
});
