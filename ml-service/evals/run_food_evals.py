"""
Evaluate photo food logging on real, weighed meals (Nutrition5k).

    export LLM_API_KEY=...   # LLM_BASE_URL and LLM_MODEL as for the service
    python evals/run_food_evals.py                                   # the 60 dev dishes, for tuning
    python evals/run_food_evals.py --cases food_cases_holdout.json   # the 60 holdout dishes: quote this, never tune on it
    python evals/run_food_evals.py --self-test                       # no API calls, no downloads: checks the harness

Each dish is a real cafeteria plate whose ingredients were weighed and whose calories and macros
are known (Nutrition5k, CC BY 4.0). Its overhead photo is downloaded once into evals/.cache/ and
sent the way the app sends one (JPEG, at most 1024 px). Three answers are compared on the same photo:

  table     the service: the model lists foods and weights, calories come from the nutrition table, and
            the weights are scaled to the average of that total and a whole-meal guess
  itemised  the same list, unscaled (what the service gave before the blend)
  direct    the general-chatbot way: the same model asked once for the meal's calories (its own call)

Reported for each: calorie error (median absolute %, and how many dishes land within 20%), protein
error, weight error, and for the table pipeline whether the main ingredient was found, the share of
calories that came from the table, and how often the range the app shows contains the true value.
Which pipeline was closer is counted dish by dish. A photo with no usable answer counts as a miss;
a run where more than 5% of dishes got none is marked invalid.

Known bias: Nutrition5k's calorie labels are the weighed amounts times the same per-gram table
the service uses, so here the table pipeline's error is recognition and portion error only.
"""
import argparse
import base64
import io
import json
import os
import random
import statistics
import sys
import time
import urllib.request

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
os.environ.setdefault('ML_SERVICE_TOKEN', 'eval')

import app as service  # noqa: E402
import food  # noqa: E402
import telemetry  # noqa: E402
from run_evals import MAX_UNAVAILABLE_SHARE, RETRY_WAITS, fingerprint, git_commit, pct  # noqa: E402

IMAGE_URL = 'https://storage.googleapis.com/nutrition5k_dataset/nutrition5k_dataset/imagery/realsense_overhead/{}/rgb.png'
CACHE = os.path.join(HERE, '.cache', 'nutrition5k')
WITHIN = 0.2

DIRECT_PROMPT = food.WHOLE_MEAL_PROMPT


def photo(dish_id):
    """The dish's overhead photo as base64 JPEG (at most 1024 px), downloaded once."""
    os.makedirs(CACHE, exist_ok=True)
    path = os.path.join(CACHE, dish_id + '.jpg')
    if not os.path.exists(path):
        from PIL import Image  # only needed to prepare the photos
        with urllib.request.urlopen(IMAGE_URL.format(dish_id), timeout=60) as response:
            image = Image.open(io.BytesIO(response.read())).convert('RGB')
        image.thumbnail((1024, 1024))
        image.save(path, 'JPEG', quality=85)
    with open(path, 'rb') as f:
        return base64.b64encode(f.read()).decode()


def direct_estimate(image_b64):
    messages = [{'role': 'user', 'content': [
        {'type': 'text', 'text': DIRECT_PROMPT},
        {'type': 'image_url', 'image_url': {'url': 'data:image/jpeg;base64,' + image_b64}}]}]
    with telemetry.generation('food_direct_baseline') as gen:
        content = service.chat_completion(messages, max_tokens=200, temperature=0.1, timeout=40, json_mode=True, rate_limit_wait=10)
        gen.finish('ok' if content else 'unavailable')
    if content is None:
        return None
    try:
        data = json.loads(content.strip().strip('`').removeprefix('json'))
        return {k: float(data[k]) for k in ('kcal', 'proteinG', 'grams')}
    except (ValueError, KeyError, TypeError, AttributeError):
        return {}


def with_retries(fn, waits):
    result = fn()
    retries = 0
    for wait in waits:
        if result is not None:
            break
        time.sleep(wait)
        retries += 1
        result = fn()
    return result, retries


def same_food(truth, predicted):
    truth, predicted = truth.lower(), (predicted or '').lower()
    return bool(predicted) and (truth == predicted or truth in predicted or predicted in truth)


def run_dish(case, image_b64, waits):
    started = time.monotonic()
    outcome, retries = with_retries(lambda: _table_or_none(image_b64), waits)
    table, status = outcome if outcome else (None, 'unavailable')
    table_seconds = round(time.monotonic() - started, 2)
    direct, _ = with_retries(lambda: direct_estimate(image_b64), waits)
    row = {'dish_id': case['dish_id'], 'truth': {k: case[k] for k in ('kcal', 'protein_g', 'mass_g')},
           'main_ingredient': case['ingredients'][0]['name'], 'retries': retries, 'table_seconds': table_seconds}
    if table and table.get('isFood'):
        t = table['totals']
        row['table'] = {'kcal': t['kcal'], 'protein_g': t['proteinG'], 'mass_g': sum(i['grams'] for i in table['items']),
                        'kcal_low': t['kcalLow'], 'kcal_high': t['kcalHigh'], 'from_table': table['fromTable'],
                        'items': [(i['name'], i['match'], i['grams'], i['kcal']) for i in table['items']]}
        row['itemised'] = {'kcal': table['basis']['itemisedKcal'], 'whole_meal_kcal': table['basis']['wholeMealKcal']}
    else:
        row['table'] = None
        row['itemised'] = None
        row['table_status'] = 'not_food' if table else status
    row['direct'] = {'kcal': direct['kcal'], 'protein_g': direct['proteinG'], 'mass_g': direct['grams']} if direct else None
    return row


def _table_or_none(image_b64):
    with telemetry.generation('food_estimate') as gen:
        result, status = food.estimate(service._food_llm, image_b64, None, 'en', gen)
        gen.finish('ok' if result else status)
    if status == 'unavailable':
        return None
    return result, status


def _abs_pct(predicted, truth):
    return abs(predicted - truth) / truth if truth else None


def _median_ci(values, seed=7, rounds=2000):
    """Median and a 95% bootstrap interval, as percentages."""
    if not values:
        return 'n/a'
    rng = random.Random(seed)
    medians = sorted(statistics.median(rng.choices(values, k=len(values))) for _ in range(rounds))
    return f"{100 * statistics.median(values):.0f}% (95% CI {100 * medians[int(0.025 * rounds)]:.0f}-{100 * medians[int(0.975 * rounds) - 1]:.0f}%)"


def summarise(rows):
    n = len(rows)
    out = {'dishes': n}
    for name in ('table', 'direct'):
        answered = [r for r in rows if r[name]]
        kcal_err = [_abs_pct(r[name]['kcal'], r['truth']['kcal']) for r in answered]
        prot = [r for r in answered if r['truth']['protein_g'] >= 5]
        out[f'{name}_answered'] = pct(len(answered), n)
        out[f'{name}_kcal_median_abs_error'] = _median_ci(kcal_err)
        out[f'{name}_kcal_within_20pct'] = pct(sum(e <= WITHIN for e in kcal_err), n)
        out[f'{name}_kcal_mean_abs_error_kcal'] = round(statistics.mean(abs(r[name]['kcal'] - r['truth']['kcal']) for r in answered)) if answered else 'n/a'
        out[f'{name}_protein_median_abs_error'] = _median_ci([_abs_pct(r[name]['protein_g'], r['truth']['protein_g']) for r in prot])
        out[f'{name}_weight_median_abs_error'] = _median_ci([_abs_pct(r[name]['mass_g'], r['truth']['mass_g']) for r in answered])
    itemised = [r for r in rows if r.get('itemised')]
    out['itemised_kcal_median_abs_error'] = _median_ci([_abs_pct(r['itemised']['kcal'], r['truth']['kcal']) for r in itemised])
    out['itemised_kcal_within_20pct'] = pct(sum(_abs_pct(r['itemised']['kcal'], r['truth']['kcal']) <= WITHIN for r in itemised), n)
    both = [r for r in rows if r['table'] and r['direct']]
    closer = sum(abs(r['table']['kcal'] - r['truth']['kcal']) < abs(r['direct']['kcal'] - r['truth']['kcal']) for r in both)
    out['table_closer_than_direct'] = pct(closer, len(both))
    answered = [r for r in rows if r['table']]
    out['main_ingredient_found'] = pct(sum(any(same_food(r['main_ingredient'], m) for _, m, _, _ in r['table']['items']) for r in answered), n)
    out['calories_from_table_mean'] = f"{100 * statistics.mean(r['table']['from_table'] for r in answered):.0f}%" if answered else 'n/a'
    out['range_contains_truth'] = pct(sum(r['table']['kcal_low'] <= r['truth']['kcal'] <= r['table']['kcal_high'] for r in answered), n)
    out['wrongly_not_food'] = sum(1 for r in rows if r.get('table_status') == 'not_food')
    unanswered = sum(1 for r in rows if not r['table'])
    out['valid_run'] = unanswered <= MAX_UNAVAILABLE_SHARE * n
    seconds = sorted(r['table_seconds'] for r in rows)
    out['median_seconds_per_photo'] = statistics.median(seconds) if seconds else None
    out['p95_seconds_per_photo'] = seconds[min(len(seconds) - 1, int(0.95 * len(seconds)))] if seconds else None
    return out


def install_scripted_model(cases):
    """A stand-in model that sees the truth: the table pipeline must then be exact, and so must direct."""
    by_image = {}

    def scripted_food(messages):
        case = by_image[messages[-1]['content'][1]['image_url']['url'].split(',', 1)[1]]
        return json.dumps({'isFood': True, 'note': '', 'items': [
            {'name': i['name'], 'match': i['name'] if i['name'] in food.TABLE else None, 'grams': max(0.1, i['grams']), 'confidence': 'high',
             **({} if i['name'] in food.TABLE else {'per100g': {'kcal': 100 * i['kcal'] / max(1, i['grams']), 'protein': 0, 'carb': 0, 'fat': 0}})}
            for i in sorted(case['ingredients'], key=lambda i: -i['kcal'])[:food.MAX_ITEMS]]})

    def scripted_food_or_whole(messages):
        if isinstance(messages[0]['content'], list) and messages[0]['content'][0]['text'] == food.WHOLE_MEAL_PROMPT:
            return scripted_direct(messages)
        return scripted_food(messages)

    def scripted_direct(messages, **kwargs):
        case = by_image[messages[-1]['content'][1]['image_url']['url'].split(',', 1)[1]]
        return json.dumps({'kcal': case['kcal'], 'proteinG': case['protein_g'], 'grams': case['mass_g']})

    service._food_llm = scripted_food_or_whole
    service.chat_completion = scripted_direct
    images = {}
    for case in cases:
        image = base64.b64encode(case['dish_id'].encode()).decode().rstrip('=')
        by_image[image] = case
        images[case['dish_id']] = image
    return images


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--cases', default='food_cases.json', help='a file in evals/ (food_cases_holdout.json is never used for tuning)')
    parser.add_argument('--limit', type=int, help='only the first N dishes (for a quick look; never with the holdout)')
    parser.add_argument('--self-test', action='store_true', help='run against a scripted model, without API calls or downloads')
    args = parser.parse_args()

    with open(os.path.join(HERE, args.cases), encoding='utf-8') as f:
        cases = json.load(f)['cases']
    if args.limit:
        cases = cases[:args.limit]

    if args.self_test:
        images = install_scripted_model(cases)
        label = 'self-test'
    else:
        if not service.LLM_API_KEY:
            sys.exit('Set LLM_API_KEY (or DEEPSEEK_API_KEY) first. Use --self-test to try the harness without one.')
        images = None
        label = service.LLM_MODEL + (f'-thinking-{service.LLM_THINKING}' if service.LLM_THINKING else '')
    print(f'Model: {label}; dishes: {args.cases} ({len(cases)})')

    rows = []
    for case in cases:
        image = images[case['dish_id']] if images else photo(case['dish_id'])
        row = run_dish(case, image, () if args.self_test else RETRY_WAITS)
        rows.append(row)
        t, d = row['table'], row['direct']
        print(f"  {case['dish_id']}  truth {case['kcal']:6.0f} kcal  table {t['kcal'] if t else '-':>6}  direct {round(d['kcal']) if d else '-':>6}"
              f"  main {row['main_ingredient']!r}")

    summary = summarise(rows)
    print('\n=== Food photos ===')
    if not summary['valid_run']:
        print('  !! INVALID RUN: too many photos got no answer. Do not quote these numbers.')
    for key, value in summary.items():
        print(f'  {key:36} {value}')

    if args.self_test:
        exact = all(r['table'] and abs(r['table']['kcal'] - r['truth']['kcal']) <= 0.02 * r['truth']['kcal'] + 2 for r in rows
                    if len(next(c for c in cases if c['dish_id'] == r['dish_id'])['ingredients']) <= food.MAX_ITEMS)
        if not exact:
            sys.exit('Self-test failed: a model that sees the truth should give the true calories.')
        return
    results = {
        'model': label, 'base_url': service.LLM_BASE_URL, 'thinking': service.LLM_THINKING or None,
        'ran_at': time.strftime('%Y-%m-%d %H:%M:%S'), 'git_commit': git_commit(), 'cases_file': args.cases, 'limit': args.limit,
        'prompt_fingerprints': {'food_system': fingerprint(food.SYSTEM_PROMPT), 'direct': fingerprint(DIRECT_PROMPT)},
        'calorie_range': food.CALORIE_RANGE,
        'summary': summary, 'dishes': rows, 'telemetry': telemetry.metrics.snapshot()['tasks'],
    }
    suffix = '' if args.cases == 'food_cases.json' else '-' + os.path.splitext(args.cases)[0].replace('food_cases_', '')
    suffix += f'-first{args.limit}' if args.limit else ''
    suffix += '' if summary['valid_run'] else '-INVALID'
    path = os.path.join(HERE, f"results-food-{label.replace('/', '_')}{suffix}.json")
    with open(path, 'w', encoding='utf-8') as f:
        json.dump(results, f, ensure_ascii=False, indent=2)
    print(f'\nFull results written to {path}')


if __name__ == '__main__':
    main()
