"""
Meal-plan nutrition from a food table, not from the model.

The model writes each meal as foods from PLAN_FOODS with grams. The calories and macros are
computed from the table (USDA SR28 values), and portions are then scaled so the meal hits its
calorie and protein targets: the model proposes the dish, arithmetic decides the amounts.

Why: when the model stated its meals' calories itself, what the listed ingredients really added up
to was a median 11% away from what it stated, and on average 10% more (docs/ai-quality.md,
"Meal plan nutrition"). Someone eating the plan exactly would have overshot their target.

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
FOOD_LIST = '; '.join(f"{name} ({f['kcal']:.0f})" for name, f in sorted(TABLE.items()))

# Portion scales the solver may use, relative to the model's own amounts: enough to fix a meal
# that is off by a lot, not so much that it stops being the dish the model described.
MIN_SCALE, MAX_SCALE = 0.5, 2.0
# A food is a "protein food" when at least this share of its calories is protein.
PROTEIN_FOOD_SHARE = 0.35
# How much a protein shortfall counts against the calorie error when fitting portions.
PROTEIN_WEIGHT = 0.5
# Units that are counted in whole pieces when the table gives one ("1 large" egg, "1 slice").
_PIECE = re.compile(r'^1 (large|medium|small|slice|piece|fruit|whole|tortilla|bagel|egg|cup, chopped)?\b', re.I)
_NOT_PIECE = re.compile(r'\b(oz|cup|tbsp|tsp|fl|ml|g)\b', re.I)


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
NOT_BOUGHT_BY = ('tablespoon', 'serving', 'pat', 'leaf', 'spear')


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

