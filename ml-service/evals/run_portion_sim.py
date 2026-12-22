"""
Personal portions, simulated: do a user's corrections make the next suggestion closer?

There is no public data of one person's meals over time, so users are simulated, but the errors are not:
the model's weight errors are the ones measured on real, weighed plates (the saved results of
run_food_evals.py on Nutrition5k). The constants in portions.py were fitted on the 60 dev dishes
(--fit); the errors replayed here come from the 120 holdout dishes, food by food.

A simulated user eats the same foods again and again. Each time, the model reads the portion with a
real error for that food, the app suggests a weight, and the user corrects it or doesn't. Compared
on the same meals:

  photo     the model's weight, as the app suggested before
  copy last the weight saved last time, whatever the photo shows
  personal  portions.py

What is simulated, and so assumed rather than measured: how much a person's portions vary, how often
they correct, and that a corrected weight is close to the truth. The scenarios vary all three,
including ones where there is nothing to learn. No model is called.

    python evals/run_portion_sim.py            # prints the table, writes results-portion-sim.json
    python evals/run_portion_sim.py --check    # also fails if it does not help, or does harm (CI)
    python evals/run_portion_sim.py --fit      # the constants, from the dev dishes
"""
import argparse
import collections
import json
import math
import os
import random
import statistics
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))

import portions  # noqa: E402

RESULTS = 'results-food-deepseek-flash-thinking-disabled{}.json'
DEV = [('', 'food_cases.json')]
HOLDOUTS = [('-holdout', 'food_cases_holdout.json'), ('-holdout2', 'food_cases_holdout2.json')]
MEALS = 12
USERS = 400

# portion sd (log) day to day, chance of correcting a weight that looks wrong, sd of the user's own
# weighing, share of one-off meals (half or double), whether the model's error for a food repeats
SCENARIOS = {
    'same portions, corrects often': dict(vary=0.1, corrects=0.9, own_error=0.1, one_off=0.0, repeats=True),
    'typical: some variation, corrects half': dict(vary=0.25, corrects=0.5, own_error=0.15, one_off=0.1, repeats=True),
    'rarely corrects': dict(vary=0.25, corrects=0.2, own_error=0.15, one_off=0.1, repeats=True),
    'portions vary a lot': dict(vary=0.6, corrects=0.5, own_error=0.15, one_off=0.1, repeats=True),
    'careless corrections': dict(vary=0.25, corrects=0.5, own_error=0.4, one_off=0.1, repeats=True),
    'nothing to learn: portions vary, errors random': dict(vary=0.8, corrects=0.5, own_error=0.15, one_off=0.1, repeats=False),
}


def same_food(a, b):
    a, b = a.lower(), (b or '').lower()
    return bool(b) and (a == b or a in b or b in a)


def weighed_pairs(sets):
    """[(food, grams the model read, grams weighed)] for every food both listed, 5 g or more."""
    pairs = []
    for suffix, cases_file in sets:
        with open(os.path.join(HERE, RESULTS.format(suffix)), encoding='utf-8') as f:
            dishes = json.load(f)['dishes']
        with open(os.path.join(HERE, cases_file), encoding='utf-8') as f:
            cases = {c['dish_id']: c for c in json.load(f)['cases']}
        for dish in dishes:
            if not dish['table']:
                continue
            weighed = {i['name'].lower(): i['grams'] for i in cases[dish['dish_id']]['ingredients']}
            for _, match, grams, _ in dish['table']['items']:
                name = match if match in weighed else next((n for n in weighed if same_food(n, match)), None)
                if name and weighed[name] >= 5:
                    pairs.append((match, grams, weighed[name]))
    return pairs


def by_food(pairs, at_least):
    foods = collections.defaultdict(list)
    for food, read, weighed in pairs:
        foods[food].append((read, weighed))
    return {f: rows for f, rows in sorted(foods.items()) if len(rows) >= at_least}


def fit(pairs):
    """One-way variance components of log(read / weighed): between foods, and within a food."""
    groups = [[math.log(r / w) for r, w in rows] for rows in by_food(pairs, 2).values()]
    n, k = sum(map(len, groups)), len(groups)
    means = [statistics.mean(g) for g in groups]
    grand = statistics.mean(x for g in groups for x in g)
    within = sum((x - m) ** 2 for g, m in zip(groups, means) for x in g) / (n - k)
    between = sum(len(g) * (m - grand) ** 2 for g, m in zip(groups, means)) / (k - 1)
    n0 = (n - sum(len(g) ** 2 for g in groups) / n) / (k - 1)
    return {'foods': k, 'pairs': n, 'food_bias_sd': round(math.sqrt(max(0.0, (between - within) / n0)), 2),
            'photo_sd': round(math.sqrt(within), 2)}


def error(suggested, eaten):
    return abs(suggested - eaten) / eaten


def simulate(foods, scenario, rng, users=USERS):
    """Errors by meal number for each way of suggesting; one food per simulated user."""
    names = list(foods)
    every_error = [math.log(r / w) for rows in foods.values() for r, w in rows]
    out = {way: [[] for _ in range(MEALS)] for way in ('photo', 'copy', 'personal')}
    for _ in range(users):
        food = rng.choice(names)
        errors = [math.log(r / w) for r, w in foods[food]] if scenario['repeats'] else every_error
        usual = rng.choice(foods[food])[1]
        # each way keeps its own history: what a user corrects depends on what they were shown
        saved = {'photo': [], 'copy': [], 'personal': []}
        for meal in range(MEALS):
            eaten = usual * math.exp(rng.gauss(0, scenario['vary']))
            if rng.random() < scenario['one_off']:
                eaten *= rng.choice((0.5, 2.0))
            read = min(2000.0, max(1.0, eaten * math.exp(rng.choice(errors))))
            will_correct, own = rng.random() < scenario['corrects'], math.exp(rng.gauss(0, scenario['own_error']))
            for way, past in saved.items():
                shown = read
                if way == 'copy' and past:
                    shown = past[-1][1]
                elif way == 'personal':
                    shown = portions.suggest(read, past[-portions.MAX_MEALS:]) or read
                out[way][meal].append(error(shown, eaten))
                looks_wrong = abs(math.log(shown / eaten)) > 0.2
                corrected = will_correct and looks_wrong
                past.append((read, max(1.0, eaten * own) if corrected else shown, corrected))
    return out


def summary(errors):
    def median(way, meals):
        return round(statistics.median(e for m in meals for e in errors[way][m]), 3)
    first, later = [0], range(MEALS - 4, MEALS)
    far = {way: round(statistics.mean(e > 0.5 for m in later for e in errors[way][m]), 3) for way in errors}
    return {'first_meal': median('photo', first), 'later': {way: median(way, later) for way in errors}, 'far_off_later': far,
            'by_meal': [median('personal', [m]) for m in range(MEALS)]}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--check', action='store_true')
    parser.add_argument('--fit', action='store_true')
    parser.add_argument('--dev', action='store_true', help='replay the dev errors instead (for trying ideas)')
    args = parser.parse_args()
    if args.fit:
        print(json.dumps(fit(weighed_pairs(DEV))))
        return
    foods = by_food(weighed_pairs(DEV if args.dev else HOLDOUTS), 3)
    rng = random.Random(20261222)
    results = {name: summary(simulate(foods, s, rng)) for name, s in SCENARIOS.items()}
    print(f"{len(foods)} foods, {sum(map(len, foods.values()))} weighed portions; {USERS} users x {MEALS} meals")
    print(f"{'median weight error, meals 9-12':48}{'photo':>8}{'copy last':>11}{'personal':>10}   off by >50%: photo / copy / personal")
    for name, r in results.items():
        a, f = r['later'], r['far_off_later']
        print(f"{name:48}{a['photo']:8.0%}{a['copy']:11.0%}{a['personal']:10.0%}   {f['photo']:.0%} / {f['copy']:.0%} / {f['personal']:.0%}   {r['by_meal']}")
    if not args.dev:
        with open(os.path.join(HERE, 'results-portion-sim.json'), 'w', encoding='utf-8') as f:
            json.dump({'foods': len(foods), 'portions': sum(map(len, foods.values())), 'users': USERS, 'meals': MEALS,
                       'scenarios': results}, f, indent=1)
            f.write('\n')
    if args.check:
        typical = results['typical: some variation, corrects half']['later']
        assert typical['personal'] <= typical['photo'] * 0.8, 'corrections should cut the typical error by a fifth'
        for name, r in results.items():
            assert r['later']['personal'] <= r['later']['photo'] + 0.02, f'worse than the photo alone: {name}'
            assert r['far_off_later']['personal'] <= r['far_off_later']['photo'] + 0.02, f'more large errors: {name}'
        print('check passed')


if __name__ == '__main__':
    main()
