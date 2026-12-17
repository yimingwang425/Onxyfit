import { Pipe, PipeTransform, inject } from '@angular/core';
import { I18n } from './i18n.service';

/** The parts of a meal that have a Chinese version; any meal-like object will do. */
interface MealLike {
  name?: string | null;
  name_zh?: string;
  recipe?: string[];
  recipe_zh?: string[];
  ingredients?: string[];
  foods?: { food: string; zh?: string; grams: number }[];
}

function zh(i18n: I18n): boolean {
  return i18n.lang() === 'zh';
}

/** `{{ meal | mealName }}`: the Chinese name for a Chinese user when there is one, else the English. */
@Pipe({ name: 'mealName', standalone: true, pure: false })
export class MealNamePipe implements PipeTransform {
  private i18n = inject(I18n);
  transform(meal: MealLike | null | undefined): string {
    if (!meal) return '';
    return (zh(this.i18n) && meal.name_zh) || meal.name || '';
  }
}

/** `*ngFor="let step of meal | mealSteps"`: the steps in Chinese when they were translated, else in English. */
@Pipe({ name: 'mealSteps', standalone: true, pure: false })
export class MealStepsPipe implements PipeTransform {
  private i18n = inject(I18n);
  transform(meal: MealLike | null | undefined): string[] {
    if (!meal) return [];
    return (zh(this.i18n) && meal.recipe_zh?.length ? meal.recipe_zh : meal.recipe) ?? [];
  }
}

/**
 * `*ngFor="let line of meal | mealIngredients"`: "120 g 鸡胸肉" from the meal's foods for a Chinese
 * user (each food in the table has a Chinese name), else the English lines.
 */
@Pipe({ name: 'mealIngredients', standalone: true, pure: false })
export class MealIngredientsPipe implements PipeTransform {
  private i18n = inject(I18n);
  private last: { meal: MealLike; zh: boolean; lines: string[] } | null = null;
  transform(meal: MealLike | null | undefined): string[] {
    if (!meal) return [];
    const z = zh(this.i18n);
    // the same array while nothing changed, so *ngFor doesn't redraw every check
    if (this.last && this.last.meal === meal && this.last.zh === z) return this.last.lines;
    const foods = meal.foods ?? [];
    const lines = z && foods.length && foods.every(f => f.zh) ? foods.map(f => `${Math.round(f.grams)} g ${f.zh}`) : meal.ingredients ?? [];
    this.last = { meal, zh: z, lines };
    return lines;
  }
}

export const MEAL_TEXT = [MealNamePipe, MealStepsPipe, MealIngredientsPipe] as const;
