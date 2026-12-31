"""
When a photo's food was read wrong, does a second look find the right one?

    export LLM_API_KEY=...
    python evals/run_food_swap_evals.py             # wrong foods on the 60 dev dishes, for tuning
    python evals/run_food_swap_evals.py --holdout   # on the 120 holdout dishes: quote this

The mistakes are real: every food the saved run_food_evals.py results list that is not on the weighed
plate, on plates where a weighed food (15 g or more) was missed. Each is marked wrong, as a user would,
and the service answers with up to 4 other foods. A hit is any of them being a food that was missed.

  second look   food.alternatives: the photo again, told what it is not
  most missed   the 4 foods missed most often on the dev dishes, whatever the photo (no model)

Bar set before the first run: ship only if the second look's hits are clearly above "most missed" on the
holdout (its 95% interval's low end above the other's rate).
"""
import argparse
import collections
import json
import os
import statistics
import sys
import time
from concurrent.futures import ThreadPoolExecutor

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
os.environ.setdefault('ML_SERVICE_TOKEN', 'eval')

import app as service  # noqa: E402
import food  # noqa: E402
from run_evals import git_commit  # noqa: E402
from run_food_evals import photo, same_food  # noqa: E402
from run_portion_sim import DEV, HOLDOUTS, RESULTS  # noqa: E402

MIN_GRAMS = 15


def wilson(hits, n, z=1.96):
    if not n:
        return 0.0, 0.0
    p, d = hits / n, 1 + z * z / n
    middle, half = (p + z * z / (2 * n)) / d, z * ((p * (1 - p) / n + z * z / (4 * n * n)) ** 0.5) / d
    return middle - half, middle + half


def mistakes(sets):
    """[{"dish_id", "wrong", "others", "missed"}] from the saved results."""
    out = []
    for suffix, cases_file in sets:
        with open(os.path.join(HERE, RESULTS.format(suffix)), encoding='utf-8') as f:
            dishes = json.load(f)['dishes']
        with open(os.path.join(HERE, cases_file), encoding='utf-8') as f:
            cases = {c['dish_id']: c for c in json.load(f)['cases']}
        for dish in dishes:
            if not dish['table']:
                continue
            plate = cases[dish['dish_id']]['ingredients']
            read = [match or name for name, match, _, _ in dish['table']['items']]
            missed = [i['name'] for i in plate if i['grams'] >= MIN_GRAMS and not any(same_food(i['name'], r) for r in read)]
            if not missed:
                continue
            for name, match, grams, _ in dish['table']['items']:
                wrong = match or name
                if grams >= MIN_GRAMS and not any(same_food(i['name'], wrong) for i in plate):
                    out.append({'dish_id': dish['dish_id'], 'wrong': wrong, 'others': [r for r in read if r != wrong], 'missed': missed})
    return out


def hit(found, case, top=food.MAX_ALTERNATIVES):
    return any(same_food(m, f) for f in found[:top] for m in case['missed'])


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--holdout', action='store_true')
    args = parser.parse_args()
    dev = mistakes(DEV)
    cases = mistakes(HOLDOUTS) if args.holdout else dev
    common = [f for f, _ in collections.Counter(m for c in {c['dish_id']: c for c in dev}.values() for m in c['missed']).most_common(food.MAX_ALTERNATIVES)]

    def ask(case):
        image = photo(case['dish_id'])
        started = time.monotonic()
        found, status = food.alternatives(service._food_llm, image, case['wrong'], case['others'])
        return dict(case, found=found or [], status=status, seconds=round(time.monotonic() - started, 2))

    with ThreadPoolExecutor(max_workers=6) as pool:
        rows = list(pool.map(ask, cases))
    n = len(rows)
    look, first, base = (sum(hit(*pair) for pair in pairs) for pairs in (
        [(r['found'], r) for r in rows], [(r['found'], r, 1) for r in rows], [(common, r) for r in rows]))
    seconds = sorted(r['seconds'] for r in rows)
    summary = {
        'mistakes': n, 'dishes': len({r['dish_id'] for r in rows}), 'unusable': sum(r['status'] != 'ok' for r in rows),
        'hit_in_4': round(look / n, 3), 'ci': [round(x, 3) for x in wilson(look, n)], 'hit_first': round(first / n, 3),
        'most_missed_hit_in_4': round(base / n, 3), 'most_missed': common,
        'seconds_median': statistics.median(seconds), 'seconds_p95': seconds[int(0.95 * (n - 1))],
    }
    for r in rows if not args.holdout else []:
        print('hit ' if hit(r['found'], r) else 'miss', r['wrong'], '->', r['found'], '| missed:', r['missed'])
    print(json.dumps(summary, indent=1))
    name = 'results-food-swap{}.json'.format('-holdout' if args.holdout else '')
    with open(os.path.join(HERE, name), 'w', encoding='utf-8') as f:
        json.dump({'ran_at': time.strftime('%Y-%m-%d %H:%M:%S'), 'git_commit': git_commit(), 'summary': summary, 'cases': rows}, f, indent=1)
        f.write('\n')


if __name__ == '__main__':
    main()
