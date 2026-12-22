import { TestBed } from '@angular/core/testing';
import { HttpTestingController } from '@angular/common/http/testing';
import { I18n } from '../i18n/i18n.service';
import { FoodItem, UsualMeal, usualFor } from '../services/food-log.service';
import { FoodLogPage } from './food-log.page';

const rice: FoodItem = { name: 'Rice', match: 'white rice', grams: 180, modelGrams: 100, learnedFrom: 3, kcal: 234, proteinG: 4.9, carbG: 50, fatG: 0.5, source: 'table' };
const tofu: FoodItem = { name: 'Tofu', match: 'tofu', grams: 80, modelGrams: 80, kcal: 60, proteinG: 7, carbG: 2, fatG: 4, source: 'table' };
const usual = (title: string, slot: UsualMeal['slot']): UsualMeal => ({ title, slot, times: 3, kcal: 294, proteinG: 12, fromTable: 1, items: [rice, tofu].map(({ modelGrams, learnedFrom, ...i }) => i) });

describe('FoodLogPage', () => {
  function open(meals: UsualMeal[] = []) {
    TestBed.inject(I18n).set('en');
    const fixture = TestBed.createComponent(FoodLogPage);
    const http = TestBed.inject(HttpTestingController);
    fixture.componentInstance.slot = 'lunch';
    fixture.componentInstance.ionViewWillEnter();
    http.expectOne(r => r.url.endsWith('/food-log/usual')).flush(meals);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    return { fixture, page: fixture.componentInstance, http, el, text: () => el.textContent ?? '' };
  }

  function readPhoto(o: ReturnType<typeof open>) {
    o.page.draftSource = 'PHOTO';
    o.page.draft = { isFood: true, items: [rice, tofu], totals: { kcal: 294, proteinG: 12, carbG: 52, fatG: 4.5, kcalLow: 147, kcalHigh: 559 }, fromTable: 1, note: '' };
    o.page.items = o.page.draft.items.map(i => ({ ...i, estimatedGrams: i.grams, perGram: { kcal: i.kcal / i.grams!, proteinG: 0, carbG: 0, fatG: 0 } }));
    o.fixture.detectChanges();
  }

  it('says when a weight comes from earlier corrections, and one tap goes back to the photo', () => {
    const o = open();
    readPhoto(o);
    expect(o.el.querySelectorAll('.personal').length).toBe(1);
    (o.el.querySelector('.personal button') as HTMLButtonElement).click();
    o.fixture.detectChanges();
    expect(o.page.items[0].grams).toBe(100);
    expect(o.el.querySelector('.personal')).toBeNull();

    // the choice is saved with what the photo said and what was shown, so it is learned from too
    o.page.save();
    const sent = o.http.expectOne(r => r.method === 'POST' && r.url.endsWith('/food-log')).request.body.items[0];
    expect([sent.modelGrams, sent.estimatedGrams, sent.grams, sent.match]).toEqual([100, 180, 100, 'white rice']);
  });

  it('offers what this reading was changed to before, and can change it back', () => {
    const o = open();
    readPhoto(o);
    o.page.items[0] = { ...o.page.items[0], swap: { name: 'Cauliflower rice', match: null, source: 'estimate', kcal: 25, proteinG: 2, carbG: 5, fatG: 0 } };
    o.fixture.detectChanges();
    expect(o.page.items[0].name).toBe('Rice'); // offered, never applied by itself
    (o.el.querySelector('.personal button') as HTMLButtonElement).click();
    o.fixture.detectChanges();
    expect([o.page.items[0].name, o.page.items[0].kcal, o.page.items[0].readAs]).toEqual(['Cauliflower rice', 45, 'white rice']);
    expect(o.page.range).toBeNull();
    expect(o.text()).toContain('The photo was read as Rice.');
    (o.el.querySelector('.personal button') as HTMLButtonElement).click();
    expect(o.page.items[0].name).toBe('Rice');
  });

  it('adds a food the photo missed at the weight of last time', () => {
    const o = open();
    readPhoto(o);
    o.page.picking = 'add';
    o.page.onPicked([{ name: 'Olive oil', match: 'olive oil', source: 'table', kcal: 884, proteinG: 0, carbG: 0, fatG: 100, grams: 10 }]);
    expect(o.page.picking).toBeNull();
    expect(o.page.items.length).toBe(3);
    expect(o.page.totals.kcal).toBe(294 + 88);
  });

  it('opens a usual meal to check, without the model', () => {
    const o = open([usual('Rice, Tofu', 'lunch')]);
    (o.el.querySelector('.usual button') as HTMLButtonElement).click();
    o.fixture.detectChanges();
    o.http.expectNone(r => r.url.endsWith('/estimate'));
    expect(o.el.querySelector('.draft .ai-tag')).toBeNull();
    expect(o.page.totals.kcal).toBe(294);
    o.page.save();
    expect(o.http.expectOne(r => r.method === 'POST' && r.url.endsWith('/food-log')).request.body.source).toBe('USUAL');
  });

  it("offers this meal's own first", () => {
    const meals = [usual('a', 'dinner'), usual('b', 'lunch'), usual('c', null), usual('d', 'lunch')];
    expect(usualFor(meals, 'lunch').map(m => m.title)).toEqual(['b', 'd', 'a']);
  });
});
