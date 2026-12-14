"""
Plan repair, simulated: does rebalancing the rest of the day bring an off-plan day back to target?

Reads real generated plans (evals/fixtures/meal_plans.json, written by
`run_evals.py --only meals --save-plans`). For every day of every plan it replays common ways a day
goes off plan, then compares where the day ends:
- without repair: the rest of the day eaten as planned;
- with repair: the rest of the day eaten as plan_foods.rebalance adjusted it.

The day's target is the plan's own total for that day, so the only thing measured is the repair.
No model is called: this is arithmetic on fixed plans and runs in CI.

    python evals/run_repair_sim.py            # prints the table, writes results-repair-sim.json
    python evals/run_repair_sim.py --check    # also fails if repair is not clearly better (CI)
"""
import argparse
import json
import os
import statistics
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))

import plan_foods  # noqa: E402

SLOTS = ('breakfast', 'lunch', 'dinner', 'snack')

# name -> (slot the event happens in, what was eaten there given the planned meal, slots still to eat)
SCENARIOS = {
    'bigger lunch (x1.25)': ('lunch', lambda m: (m['calories'] * 1.25, m['macros']['p'] * 1.25), ('dinner', 'snack')),
    'big lunch (x1.5)': ('lunch', lambda m: (m['calories'] * 1.5, m['macros']['p'] * 1.5), ('dinner', 'snack')),
    'restaurant lunch (1000 kcal)': ('lunch', lambda m: (1000, 35), ('dinner', 'snack')),
    'light lunch (x0.6)': ('lunch', lambda m: (m['calories'] * 0.6, m['macros']['p'] * 0.6), ('dinner', 'snack')),
    'skipped breakfast': ('breakfast', lambda m: (0, 0), ('lunch', 'dinner', 'snack')),
    'afternoon treat instead of snack (350 kcal)': ('snack', lambda m: (350, 5), ('dinner',)),
}


def load_days(path):
    with open(path, encoding='utf-8') as f:
        data = json.load(f)
    days = []
    for profile, plan in data['plans'].items():
        for day, meals in sorted(plan.items()):
            if all(isinstance(meals.get(s), dict) and meals[s].get('foods') for s in SLOTS):
                days.append((profile, day, meals))
    return data, days


def simulate(days):
    rows = {}
    for name, (slot, eaten_fn, rest) in SCENARIOS.items():
        before, after, protein_before, protein_after, statuses, scales = [], [], [], [], [], []
        for _, _, meals in days:
            target = sum(meals[s]['calories'] for s in SLOTS)
            target_p = sum(meals[s]['macros']['p'] for s in SLOTS)
            ate_kcal, ate_p = eaten_fn(meals[slot])
            eaten_slots = [s for s in SLOTS if s not in rest and s != slot]
            eaten_kcal = ate_kcal + sum(meals[s]['calories'] for s in eaten_slots)
            eaten_p = ate_p + sum(meals[s]['macros']['p'] for s in eaten_slots)
            rest_meals = {s: meals[s] for s in rest}
            r = plan_foods.rebalance(rest_meals, eaten_kcal, eaten_p, target, target_p)
            statuses.append(r['status'])
            planned_rest = sum(m['calories'] for m in rest_meals.values())
            planned_rest_p = sum(m['macros']['p'] for m in rest_meals.values())
            adjusted = r['meals']
            rest_kcal = sum(adjusted[s]['calories'] if s in adjusted else rest_meals[s]['calories'] for s in rest)
            rest_p = sum(adjusted[s]['macros']['p'] if s in adjusted else rest_meals[s]['macros']['p'] for s in rest)
            for s, m in adjusted.items():
                scales.append(m['calories'] / rest_meals[s]['calories'])
            before.append((eaten_kcal + planned_rest - target) / target)
            after.append((eaten_kcal + rest_kcal - target) / target)
            protein_before.append((eaten_p + planned_rest_p) / target_p)
            protein_after.append((eaten_p + rest_p) / target_p)
        n = len(before)
        rows[name] = {
            'days': n,
            'without_repair_within_5pct': round(sum(abs(x) <= 0.05 for x in before) / n, 3),
            'with_repair_within_5pct': round(sum(abs(x) <= 0.05 for x in after) / n, 3),
            'without_repair_within_10pct': round(sum(abs(x) <= 0.10 for x in before) / n, 3),
            'with_repair_within_10pct': round(sum(abs(x) <= 0.10 for x in after) / n, 3),
            'median_day_error_without': round(statistics.median(before), 3),
            'median_day_error_with': round(statistics.median(after), 3),
            'median_protein_reached_without': round(statistics.median(protein_before), 3),
            'median_protein_reached_with': round(statistics.median(protein_after), 3),
            'smallest_meal_scale': round(min(scales), 2) if scales else None,
            'largest_meal_scale': round(max(scales), 2) if scales else None,
            'status': {s: statuses.count(s) for s in sorted(set(statuses))},
        }
    return rows


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--plans', default=os.path.join(HERE, 'fixtures', 'meal_plans.json'))
    parser.add_argument('--check', action='store_true', help='exit non-zero if repair does not clearly help')
    args = parser.parse_args()

    data, days = load_days(args.plans)
    rows = simulate(days)
    print(f"{len(days)} plan days from {len(data['plans'])} plans ({data.get('model')}, {data.get('git_commit')})\n")
    print(f"{'scenario':46} {'within 5%: without -> with':>28} {'median error':>20} {'protein':>14} {'meal scale':>12}")
    for name, r in rows.items():
        print(f"{name:46} {r['without_repair_within_5pct']:>12.0%} -> {r['with_repair_within_5pct']:<12.0%}"
              f"{r['median_day_error_without']:>+8.1%} -> {r['median_day_error_with']:<+8.1%}"
              f"{r['median_protein_reached_without']:>6.2f}->{r['median_protein_reached_with']:<6.2f}"
              f"{r['smallest_meal_scale']:>6}-{r['largest_meal_scale']}")
    out = {'plans_file': os.path.relpath(args.plans, HERE), 'plans_commit': data.get('git_commit'),
           'repair_bounds': plan_foods.REPAIR_BOUNDS, 'on_track': plan_foods.ON_TRACK, 'scenarios': rows}
    path = os.path.join(HERE, 'results-repair-sim.json')
    with open(path, 'w', encoding='utf-8') as f:
        json.dump(out, f, ensure_ascii=False, indent=2)
    print(f'\nWritten to {path}')

    if args.check:
        low, high = plan_foods.REPAIR_BOUNDS
        problems = []
        for name, r in rows.items():
            if r['with_repair_within_10pct'] < r['without_repair_within_10pct']:
                problems.append(f'{name}: repair made more days miss by 10%')
            if r['smallest_meal_scale'] is not None and r['smallest_meal_scale'] < low - 0.1:
                problems.append(f'{name}: a meal shrank to {r["smallest_meal_scale"]}x')
            if r['largest_meal_scale'] is not None and r['largest_meal_scale'] > high + 0.1:
                problems.append(f'{name}: a meal grew to {r["largest_meal_scale"]}x')
            # fewer calories can mean a little less protein (measured: a 1000 kcal restaurant lunch
            # costs about 4 points); more than that on a day already short is a regression
            if r['median_protein_reached_with'] < min(1.0, r['median_protein_reached_without']) - 0.05:
                problems.append(f'{name}: repair cost protein the day needed')
        if problems:
            sys.exit('Repair check failed:\n  ' + '\n  '.join(problems))
        print('Repair check passed.')


if __name__ == '__main__':
    main()
