"""
Meal-plan nutrition from a food table, not from the model.

The model writes each meal as foods from PLAN_FOODS with grams. The calories and macros are
computed from the table (USDA SR28 values), and portions are then scaled so the meal hits its
calorie and protein targets: the model proposes the dish, arithmetic decides the amounts.

Why: when the model stated its meals' calories itself, what the listed ingredients really added up
to was a median 11% away from what it stated, and on average 10% more (docs/ai-quality.md,
"Meal plan nutrition"). Someone eating the plan exactly would have overshot their target.

The same solver repairs a day that went off plan (rebalance): the meals still to eat are rescaled,
within limits, so the day lands near its target.

data/plan_foods.csv: 448 everyday foods picked from USDA SR28 (public domain) with the help of a
model, which chose entries and wrote the plain names and aisles; every number is USDA's.
"""
import csv
import os
import re

HERE = os.path.dirname(os.path.abspath(__file__))
NUTRIENTS = ('kcal', 'protein', 'carb', 'fat')


def load_table(path=os.path.join(HERE, 'data', 'plan_foods.csv')):
    table = {}
    with open(path, encoding='utf-8') as f:
        for row in csv.DictReader(f):
            table[row['name']] = {
                'id': row['id'], 'name': row['name'], 'zh': row['zh'], 'aisle': row['aisle'],
                'kcal': float(row['kcal']), 'protein': float(row['protein']),
                'carb': float(row['carb']), 'fat': float(row['fat']),
                # allergens a typical version contains: the model's tags (from USDA's description,
                # reviewed) together with the app's keyword check, so either one is enough to exclude it
                'allergens': frozenset(a for a in row['allergens'].split(';') if a),
                'raw_id': row['raw_id'] or None,
                'measure': row['measure'], 'measure_g': float(row['measure_g']) if row['measure_g'] else None,
            }
    return table


TABLE = load_table()
BY_ID = {f['id']: f for f in TABLE.values()}

# Shown to the model: every food with its calories per 100 g, so it can tell dry from cooked.
def food_list(exclude=frozenset(), table=TABLE):
    """'name (kcal); ...' for the prompt, without foods tagged with any allergen in exclude."""
    return '; '.join(f"{name} ({f['kcal']:.0f})" for name, f in sorted(table.items()) if not f['allergens'] & set(exclude))


FOOD_LIST = food_list()

# Portion scales the solver may use, relative to the model's own amounts: enough to fix a meal
# that is off by a lot, not so much that it stops being the dish the model described.
MIN_SCALE, MAX_SCALE = 0.5, 2.0
# A food is a "protein food" when at least this share of its calories is protein.
PROTEIN_FOOD_SHARE = 0.35
# How much a protein shortfall counts against the calorie error when fitting portions.
PROTEIN_WEIGHT = 0.5
# Units that are counted in whole pieces when the table gives one ("1 large" egg, "1 slice").
_PIECE = re.compile(r'^1 (large|medium|small|slice|piece|fruit|whole|tortilla|bagel|egg|cup, chopped)?\b', re.I)
_NOT_PIECE = re.compile(r'\b(oz|cup|tbsp|tsp|fl|ml|g|tablespoon|teaspoon|pat|serving)\b', re.I)


def _number(value, low, high):
    if isinstance(value, bool):
        return None
    try:
        value = float(value)
    except (TypeError, ValueError):
        return None
    return value if low <= value <= high else None


def parse_ingredients(raw, table=TABLE):
    """
    The model's ingredients, checked: [{"food": table name, "grams": n}]. Returns (ingredients,
    problems); problems name foods that are not in the table or amounts that make no sense.
    """
    if not isinstance(raw, list) or not raw:
        return None, ['no ingredients']
    out, problems = [], []
    for entry in raw:
        if not isinstance(entry, dict):
            problems.append('an ingredient is not an object')
            continue
        name = str(entry.get('food') or '').strip().lower()
        grams = _number(entry.get('grams'), 0.5, 1500)
        if name not in table:
            problems.append(f'"{name}" is not in the food list')
        elif grams is None:
            problems.append(f'"{name}" has no sensible weight in grams')
        else:
            out.append({'food': name, 'grams': grams})
    return out, problems


def nutrition(ingredients, table=TABLE):
    """Totals of a list of {"food", "grams"}: kcal, protein, carb, fat."""
    totals = dict.fromkeys(NUTRIENTS, 0.0)
    for i in ingredients:
        f = table[i['food']]
        for k in NUTRIENTS:
            totals[k] += f[k] * i['grams'] / 100
    return totals


def is_protein_food(food):
    return food['kcal'] > 0 and food['protein'] * 4 / food['kcal'] >= PROTEIN_FOOD_SHARE


def solve_portions(ingredients, kcal_target, protein_target=0, table=TABLE, bounds=(MIN_SCALE, MAX_SCALE)):
    """
    Two scale factors, one for the protein foods and one for everything else, chosen so the meal
    is as close as possible to its calorie target, and short of its protein target as little as
    that allows.
    Bounded (MIN_SCALE..MAX_SCALE by default) so the dish stays recognisable. Returns (scale_protein,
    scale_other). A grid search: small, exact and easy to reason about.
    """
    kp = ko = pp = po = 0.0
    for i in ingredients:
        f = table[i['food']]
        kcal, protein = f['kcal'] * i['grams'] / 100, f['protein'] * i['grams'] / 100
        if is_protein_food(f):
            kp, pp = kp + kcal, pp + protein
        else:
            ko, po = ko + kcal, po + protein
    low, high = bounds
    steps = [low + n * 0.01 for n in range(int(round((high - low) / 0.01)) + 1)]
    best, best_cost = (1.0, 1.0), None
    for sp in (steps if kp > 0 else [1.0]):
        for so in (steps if ko > 0 else [1.0]):
            kcal = sp * kp + so * ko
            protein = sp * pp + so * po
            cost = ((kcal - kcal_target) / kcal_target) ** 2
            # calories drive the weight outcome; a meal short on protein can be made up over the day
            if protein_target > 0 and protein < protein_target:
                cost += PROTEIN_WEIGHT * ((protein_target - protein) / protein_target) ** 2
            # prefer staying close to the recipe as written when the targets allow it
            cost += 0.002 * ((sp - 1) ** 2 + (so - 1) ** 2)
            if best_cost is None or cost < best_cost:
                best, best_cost = (sp, so), cost
    return best


def _pieces(food):
    """Grams per piece when the food is bought and eaten in pieces (eggs, slices), else None."""
    desc = food.get('measure') or ''
    if food.get('measure_g') and _PIECE.match(desc) and not _NOT_PIECE.search(desc.split(' ', 1)[1] if ' ' in desc else ''):
        return food['measure_g']
    return None


def round_grams(food, grams):
    """Amounts a person would weigh: whole pieces, 5 g steps, or 1 g for small amounts."""
    piece = _pieces(food)
    if piece and grams >= piece * 0.75:
        return round(grams / piece) * piece
    if grams >= 20:
        return float(round(grams / 5) * 5)
    return float(max(1, round(grams)))


def ground(ingredients, kcal_target, protein_target=0, table=TABLE, bounds=(MIN_SCALE, MAX_SCALE)):
    """
    Scale and round a meal's ingredients to its targets. Returns the meal's nutrition fields:
    {"calories", "macros", "ingredients" (display strings), "foods" (structured, with per-food
    numbers), "fit"} where fit is the calorie error left after scaling, as a fraction.
    """
    sp, so = solve_portions(ingredients, kcal_target, protein_target, table, bounds)
    foods = []
    for i in ingredients:
        f = table[i['food']]
        grams = round_grams(f, i['grams'] * (sp if is_protein_food(f) else so))
        foods.append({
            'food': f['name'], 'zh': f['zh'], 'id': f['id'], 'grams': grams,
            'kcal': round(f['kcal'] * grams / 100), 'proteinG': round(f['protein'] * grams / 100, 1),
            'carbG': round(f['carb'] * grams / 100, 1), 'fatG': round(f['fat'] * grams / 100, 1),
            'buy': to_buy(f, grams),
        })
    totals = nutrition([{'food': x['food'], 'grams': x['grams']} for x in foods], table)
    kcal = round(totals['kcal'])
    return {
        'calories': kcal,
        'macros': {'p': round(totals['protein']), 'c': round(totals['carb']), 'f': round(totals['fat'])},
        'ingredients': [label(table[x['food']], x['grams']) for x in foods],
        'foods': foods,
        'fit': round(abs(kcal - kcal_target) / kcal_target, 3) if kcal_target else 0.0,
    }


def label(food, grams):
    """How an ingredient reads in the recipe: '100 g egg, whole, raw (2 large)'."""
    amount = f'{grams:g} g'
    piece = _pieces(food)
    if piece and grams >= piece * 0.75:
        n = round(grams / piece)
        unit = food['measure'].split(' ', 1)[1] if ' ' in food['measure'] else ''
        return f'{amount} {food["name"]} ({n} {unit})'.replace(' )', ')')
    return f'{amount} {food["name"]}'


MATCH_ON_PROTEIN = ('meat and poultry', 'fish and seafood')


def uncooked(food, grams, table_by_id=None):
    """
    For a cooked food: (uncooked food, grams to buy). A grain, pasta or legume keeps its energy
    when cooked (it only takes up water); meat and fish lose fat to the pan, so they are matched on
    protein, which stays. None when the food is bought as it is.
    """
    by_id = table_by_id or BY_ID
    raw = by_id.get(food.get('raw_id')) if food.get('raw_id') else None
    basis = 'protein' if food.get('aisle') in MATCH_ON_PROTEIN else 'kcal'
    if not raw or raw[basis] <= 0:
        return None
    return raw, grams * food[basis] / raw[basis]


# measures for eating, not for buying: these foods go on the list by weight
NOT_BOUGHT_BY = ('leaf', 'spear')


def to_buy(food, grams):
    """
    What goes on the shopping list for this much of a food: {"food", "zh", "aisle", "grams"}, plus
    "piece" and "unit" for foods bought by the piece. A cooked food with an uncooked form in the
    table (grains, pasta, legumes, meat, fish) is bought uncooked, in the amount that cooks up to it.
    """
    raw = uncooked(food, grams)
    item, amount = (raw[0], raw[1]) if raw else (food, grams)
    out = {'food': item['name'], 'zh': item['zh'], 'aisle': item['aisle'], 'grams': round(amount, 1)}
    piece = _pieces(item)
    unit = item['measure'].split(' ', 1)[1].split(',')[0].strip() if piece and ' ' in item['measure'] else ''
    if piece and unit not in NOT_BOUGHT_BY:
        out['piece'] = piece
        out['unit'] = unit
    return out


# Plan repair. A day is "on track" when the meals left already land within this share of the target.
ON_TRACK = 0.05
# How far the meals still to eat may move from the plan: the most a meal's portions shrink or grow.
# The floor is deliberate: an overshoot is not made up by skipping food (that tends to end in a
# bigger overshoot later); what the day cannot absorb is left to the weekly adjustment.
REPAIR_BOUNDS = (0.7, 1.3)


def meal_ingredients(meal, table=TABLE):
    """A planned meal's {"food", "grams"} list from its foods, or None when it has none we know."""
    foods = meal.get('foods') if isinstance(meal, dict) else None
    if not isinstance(foods, list) or not foods:
        return None
    out = []
    for f in foods:
        name = f.get('food') if isinstance(f, dict) else None
        grams = f.get('grams') if isinstance(f, dict) else None
        if name not in table or not isinstance(grams, (int, float)) or not 0 < grams <= 1500:
            return None
        out.append({'food': name, 'grams': float(grams)})
    return out


def rebalance(meals, eaten_kcal, eaten_protein, target_kcal, target_protein, table=TABLE):
    """
    Rescale the meals still to eat today so the day lands near its target, after what was eaten
    went off plan. meals: {slot: planned meal with foods}. Returns
    {"status": "on_track" | "adjusted" | "partial" | "not_possible",
     "meals": {slot: grounded meal, with "before" kcal}, "day": {...}}.
    "partial": the meals moved as far as allowed and the day still misses by more than ON_TRACK.
    """
    plans = {slot: meal_ingredients(m, table) for slot, m in meals.items()}
    movable = {slot: ing for slot, ing in plans.items() if ing}
    fixed_kcal = sum(_amount(m.get("calories")) for slot, m in meals.items() if not plans[slot])
    fixed_protein = sum(_amount((m.get("macros") or {}).get("p")) for slot, m in meals.items() if not plans[slot])
    planned = {slot: nutrition(ing, table) for slot, ing in movable.items()}
    planned_kcal = sum(n['kcal'] for n in planned.values())
    planned_protein = sum(n['protein'] for n in planned.values())
    day_before = eaten_kcal + fixed_kcal + planned_kcal
    day = {
        'targetKcal': round(target_kcal), 'targetProteinG': round(target_protein),
        'eatenKcal': round(eaten_kcal), 'eatenProteinG': round(eaten_protein, 1),
        'plannedKcal': round(day_before), 'plannedProteinG': round(eaten_protein + fixed_protein + planned_protein, 1),
    }
    if not movable or target_kcal <= 0:
        return {'status': 'not_possible', 'meals': {}, 'day': {**day, 'adjustedKcal': round(day_before)}}
    if abs(day_before - target_kcal) / target_kcal <= ON_TRACK:
        return {'status': 'on_track', 'meals': {}, 'day': {**day, 'adjustedKcal': round(day_before)}}

    budget = max(0.0, target_kcal - eaten_kcal - fixed_kcal)
    protein_left = max(0.0, target_protein - eaten_protein - fixed_protein)
    low, high = REPAIR_BOUNDS
    share = min(high, max(low, budget / planned_kcal)) if planned_kcal > 0 else 1.0
    out, after_kcal, after_protein = {}, eaten_kcal + fixed_kcal, eaten_protein + fixed_protein
    for slot, ing in movable.items():
        n = planned[slot]
        # each meal keeps its share of what is left. Protein is held at least at the plan's, so a cut
        # comes from the rest of the plate; when the day is short of protein, more is asked for
        need = protein_left * n['protein'] / planned_protein if planned_protein else 0
        meal = ground(ing, n['kcal'] * share, min(n['protein'] * high, max(n['protein'], need)), table, REPAIR_BOUNDS)
        meal.pop('fit', None)
        source = meals[slot]
        meal.update({'name': source.get('name'), 'recipe': source.get('recipe', []), 'before': round(n['kcal'])})
        for key in ('name_zh', 'recipe_zh'):
            if source.get(key):
                meal[key] = source[key]
        out[slot] = meal
        after_kcal += meal['calories']
        after_protein += sum(f['proteinG'] for f in meal['foods'])
    status = 'adjusted' if abs(after_kcal - target_kcal) / target_kcal <= ON_TRACK else 'partial'
    day.update({'adjustedKcal': round(after_kcal), 'adjustedProteinG': round(after_protein, 1)})
    return {'status': status, 'meals': out, 'day': day}


def _amount(value):
    return float(value) if isinstance(value, (int, float)) and not isinstance(value, bool) else 0.0
