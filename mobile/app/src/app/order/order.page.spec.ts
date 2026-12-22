import { TestBed } from '@angular/core/testing';
import { HttpTestingController } from '@angular/common/http/testing';
import { Router } from '@angular/router';
import { I18n } from '../i18n/i18n.service';
import { Choice, Dish, OrderBudget } from '../services/order.service';
import { OrderPage } from './order.page';

const budget: OrderBudget = {
  status: 'ok', slot: 'lunch', kcal: 720, proteinG: 46, dayKcal: 2150, eatenKcal: 450, keptKcal: 980,
  assumedEaten: [], keptFor: ['dinner', 'snack'], training: true,
};
const food = (name: string, role: 'staple' | 'protein') => ({ food: name, role, grams: 100, kcal: 300, proteinG: 15, carbG: 30, fatG: 8, source: 'table' as const });
const dish = (name: string): Dish => ({
  name, type: 'main', allergens: [], basis: 'estimate', kcal: 600, proteinG: 30, carbG: 60, fatG: 16, kcalLow: 500, kcalHigh: 720,
  foods: [food('cooked rice', 'staple'), food('beef', 'protein')],
});
const choice: Choice = {
  budget,
  picks: [{ dish: 0, changes: ['half_staple'], with: 1, items: [...dish('a').foods, ...dish('b').foods], kcal: 710, proteinG: 45, carbG: 60, fatG: 16, verdict: 'fit' }],
  others: [], blocked: [{ dish: 2, allergens: ['PEANUT'], avoid: ['celery'] }], allergies: ['PEANUT'],
};

describe('OrderPage', () => {
  function open() {
    TestBed.inject(I18n).set('en');
    const fixture = TestBed.createComponent(OrderPage);
    const http = TestBed.inject(HttpTestingController);
    fixture.componentInstance.slot = 'lunch';
    fixture.componentInstance.ionViewWillEnter();
    http.expectOne(r => r.url.endsWith('/order/budget')).flush(budget);
    fixture.detectChanges();
    return { fixture, page: fixture.componentInstance, http, text: () => (fixture.nativeElement as HTMLElement).textContent ?? '' };
  }

  function read(o: ReturnType<typeof open>, typical = false) {
    o.page.readText('a menu');
    o.http.expectOne(r => r.url.endsWith('/order/read')).flush({ isMenu: true, typical, dishes: [dish('Beef rice'), dish('Tea egg'), dish('Satay')], unread: [] });
    o.http.expectOne(r => r.url.endsWith('/order/choose')).flush(choice);
    o.fixture.detectChanges();
  }

  it('says how the room for this meal was worked out', () => {
    const o = open();
    expect(o.page.budgetLine).toBe('Training day 2,150 kcal · 450 eaten · 980 kept for dinner and snack');
  });

  it('shows the pick with its changes in words, what was left out, and the allergy caution', () => {
    const o = open();
    read(o);
    expect(o.page.changes(choice.picks[0])).toBe('half the rice, add Tea egg');
    expect(o.text()).toContain('Peanuts, celery');
    expect(o.text()).toContain('Tell the staff about your allergy');
    expect(o.text().toLowerCase()).not.toContain('safe');
  });

  it('chooses again for another meal without reading the menu again', () => {
    const o = open();
    read(o);
    o.page.setSlot('dinner');
    o.http.expectNone(r => r.url.endsWith('/order/read'));
    expect(o.http.expectOne(r => r.url.endsWith('/order/choose')).request.body.slot).toBe('dinner');
  });

  it('logs the pick and goes to the food page', () => {
    const o = open();
    read(o);
    const go = spyOn(TestBed.inject(Router), 'navigate').and.resolveTo(true);
    o.page.log(choice.picks[0], 0);
    const body = o.http.expectOne(r => r.url.endsWith('/food-log') && r.method === 'POST');
    expect(body.request.body.source).toBe('MENU');
    expect(body.request.body.title).toBe('Beef rice (half the rice, add Tea egg)');
    expect(body.request.body.items.length).toBe(3);
    body.flush({});
    expect(go.calls.mostRecent().args[1]?.queryParams).toEqual({ slot: 'lunch', logged: 1 });
  });

  it('says so when there is nothing to order from', () => {
    const o = open();
    o.page.readText('hello');
    o.http.expectOne(r => r.url.endsWith('/order/read')).flush({ isMenu: false, typical: false, dishes: [], unread: [] });
    o.fixture.detectChanges();
    expect(o.text()).toContain('No dishes found');
  });
});
