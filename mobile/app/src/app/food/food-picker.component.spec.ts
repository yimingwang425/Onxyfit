import { TestBed } from '@angular/core/testing';
import { HttpTestingController } from '@angular/common/http/testing';
import { I18n } from '../i18n/i18n.service';
import { FoodItem, editable, fromPick, shareFromTable, swapFood } from '../services/food-log.service';
import { FoodTable, PickFood, startingGrams } from '../services/food-table';
import { FoodPickerComponent } from './food-picker.component';

const ROWS: [string, string, number, number, number, number][] = [
  ['scrambled eggs', '炒蛋|炒鸡蛋', 148, 10, 1.6, 11],
  ['egg whites', '蛋白|蛋清', 52, 11, 0.7, 0.2],
  ['eggs', '鸡蛋', 143, 13, 0.7, 9.5],
  ['egg rolls', '炸蛋卷', 250, 8, 28, 12],
  ['chicken breast', '鸡胸肉|鸡胸', 165, 31, 0, 3.6],
  ['veggie burgers', '素汉堡', 177, 16, 14, 6],
];
const table = new FoodTable(ROWS);
const eggs: FoodItem = { name: 'Scrambled eggs', match: 'scrambled eggs', grams: 200, modelGrams: 200, kcal: 296, proteinG: 20, carbG: 3.2, fatG: 22, source: 'table' };
const toast: FoodItem = { name: 'Toast', match: 'toast', grams: 40, modelGrams: 40, kcal: 120, proteinG: 4, carbG: 20, fatG: 2, source: 'table' };

describe('Changing a food', () => {
  it('finds foods in either language, by any of their names, best first', () => {
    const names = (q: string, lang: 'zh' | 'en' = 'en') => table.search(q, lang).map(f => f.name);
    expect(names('egg')).toEqual(['Eggs', 'Egg rolls', 'Egg whites', 'Scrambled eggs']);
    expect(names('EGG whites ')).toEqual(['Egg whites']);
    expect(names('breast chicken')).toEqual(['Chicken breast']);
    expect(names('蛋清', 'zh')).toEqual(['蛋白']);
    expect(names('蛋白')).toEqual(['Egg whites']);
    expect(names('  ')).toEqual([]);
    // a kind of egg before a roll made with egg
    expect(names('蛋', 'zh').slice(0, 2)).toEqual(['炒蛋', '鸡蛋']);
  });

  it('keeps the weight, takes the new numbers, and remembers what was read', () => {
    const changed = swapFood(editable(eggs), table.get('egg whites', 'en')!);
    expect([changed.grams, changed.kcal, changed.proteinG, changed.readAs, changed.modelGrams]).toEqual([200, 104, 22, 'scrambled eggs', undefined]);
    // changed twice: the mistake is still the first reading; picking that puts the reading back
    const again = swapFood(changed, table.get('eggs', 'en')!);
    expect(again.readAs).toBe('scrambled eggs');
    const back = swapFood(again, table.get('scrambled eggs', 'en')!);
    expect([back.kcal, back.readAs, back.original, back.modelGrams]).toEqual([296, undefined, undefined, 200]);
  });

  it('does not count a change to words or a usual meal as a photo mistake', () => {
    const { modelGrams, ...said } = eggs;
    expect(swapFood(editable(said), table.get('egg whites', 'en')!).readAs).toBeUndefined();
  });

  it('starts an added food at a sensible weight', () => {
    const food = (kcal: number, grams?: number): PickFood => ({ name: 'x', match: null, source: 'table', kcal, proteinG: 0, carbG: 0, fatG: 0, grams });
    expect([food(884), food(600), food(130), food(884, 5)].map(startingGrams)).toEqual([10, 30, 100, 5]);
  });

  it('works out how much comes from the nutrition table', () => {
    const guess: PickFood = { name: 'Beef noodles', match: null, source: 'estimate', kcal: 100, proteinG: 5, carbG: 12, fatG: 3 };
    expect(shareFromTable([eggs, fromPick(guess, 296)])).toBe(0.5);
    expect(shareFromTable([])).toBeNull();
  });

  function open(item: FoodItem | null, image: string | null) {
    TestBed.inject(I18n).set('en');
    const fixture = TestBed.createComponent(FoodPickerComponent);
    const http = TestBed.inject(HttpTestingController);
    fixture.componentRef.setInput('item', item && editable(item));
    fixture.componentRef.setInput('image', image);
    fixture.componentRef.setInput('others', [editable(toast)]);
    const picked: PickFood[][] = [];
    fixture.componentInstance.picked.subscribe(p => picked.push(p));
    fixture.detectChanges();
    http.expectOne('assets/foods.json').flush(ROWS);
    http.expectOne(r => r.url.endsWith('/food-log/foods')).flush([
      { name: 'Toast', match: 'toast', source: 'table', grams: 40, kcal: 300, proteinG: 10, carbG: 50, fatG: 5, times: 9 },
      { name: '鸡胸肉', match: 'chicken breast', source: 'table', grams: 150, kcal: 165, proteinG: 31, carbG: 0, fatG: 3.6, times: 4 },
    ]);
    const el = fixture.nativeElement as HTMLElement;
    const buttons = () => Array.from(el.querySelectorAll<HTMLButtonElement>('.chips button, .row')).map(b => b.textContent!.trim());
    return { fixture, http, el, picked, buttons };
  }

  it('looks at the photo again, told what it is not, and offers the foods the user logs', () => {
    const o = open(eggs, 'aGk=');
    const look = o.http.expectOne(r => r.url.endsWith('/food-log/alternatives'));
    expect(look.request.body).toEqual({ image: 'aGk=', wrong: 'scrambled eggs', others: ['toast'] });
    look.flush(['egg whites', 'not in the table']);
    o.fixture.detectChanges();
    // toast is on the plate already
    expect(o.buttons()).toEqual(['Egg whites', 'Chicken breast']);
    o.el.querySelector<HTMLButtonElement>('.chips button')!.click();
    expect(o.picked[0][0].match).toBe('egg whites');
  });

  it('asks the model nothing when a food is added', () => {
    const o = open(null, null);
    o.http.expectNone(r => r.url.endsWith('/alternatives'));
    expect(o.buttons()).toEqual([]);
    o.fixture.detectChanges();
    expect(o.buttons()).toEqual(['Chicken breast']);
  });

  it('estimates a food the table lacks from its name and the weight', () => {
    const o = open(eggs, null);
    o.fixture.componentInstance.query.set('beef noodles');
    o.fixture.detectChanges();
    expect(o.el.textContent).toContain('Not in the nutrition table.');
    o.el.querySelector<HTMLButtonElement>('.ask')!.click();
    const ask = o.http.expectOne(r => r.url.endsWith('/food-log/estimate'));
    expect(ask.request.body.text).toBe('beef noodles 200 g');
    ask.flush({ isFood: true, items: [{ name: 'Beef noodles', match: null, grams: 200, kcal: 260, proteinG: 14, carbG: 34, fatG: 7, source: 'estimate' }], totals: null, fromTable: 0, note: '' });
    expect(o.picked[0][0]).toEqual(jasmine.objectContaining({ name: 'Beef noodles', source: 'estimate', kcal: 130 }));
  });
});
