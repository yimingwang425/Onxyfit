"""
Evaluate the LLM-facing parts of the meal service against a real model.

    export LLM_API_KEY=...            # or DEEPSEEK_API_KEY
    export LLM_BASE_URL=...           # optional, defaults to DeepSeek
    export LLM_MODEL=...              # optional, defaults to deepseek-flash
    export LLM_THINKING=disabled      # optional: compare with thinking on and off
    export LLM_PRICE_INPUT_PER_MTOK=0.3 LLM_PRICE_CACHED_INPUT_PER_MTOK=0.006 LLM_PRICE_OUTPUT_PER_MTOK=1.2   # optional: cost
    python evals/run_evals.py                 # meal generation
    python evals/run_evals.py --pause 2       # seconds between calls, for rate-limited keys
    python evals/run_evals.py --self-test     # no API calls: checks the harness itself with a scripted model

The coach and food logging have their own runners (run_coach_evals.py, run_food_evals.py). The
classifier of the first assistant was measured here too; it was retired when the coach replaced it.

What is measured:

  meals   Across a set of user profiles: how often a week of meals is produced, how many LLM calls
          it takes, how often the model's FIRST answer breaks the user's allergies (which the
          checker then catches), whether meals stay within the ingredient limit of the user's
          cooking effort, and how close each meal and each day comes to its calorie and protein
          targets, computed from the meal's foods and grams in the USDA table (plan_foods.py).

Results are printed and written to evals/results-<model>.json. They describe one model on one run;
meal generation is sampled at temperature 0.7, so expect some variation between runs.

How the numbers are counted:
  - Every case counts. A case the model never answered (after retries) is a failure, not left out:
    leaving it out once turned 1 answer out of 63 into "100% accuracy".
  - Each rate comes with its 95% Wilson confidence interval. With 60-odd cases an interval is
    typically +-10 points, so two models within that of each other are not shown to differ.
  - A run where more than MAX_UNAVAILABLE_SHARE of calls got no answer is marked invalid and
    written to results-...-INVALID.json, so it can't be quoted by mistake.
  - Each results file records the prompt's fingerprint and the git commit it was run at.
"""
import argparse
import hashlib
import json
import math
import os
import statistics
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
os.environ.setdefault('ML_SERVICE_TOKEN', 'eval')

import app as service  # noqa: E402
import plan_foods  # noqa: E402
import telemetry  # noqa: E402

# More unanswered calls than this and the run says nothing about the model, only about the provider.
MAX_UNAVAILABLE_SHARE = 0.05
# Waits, in seconds, before asking again about a case the model did not answer (the coach and
# food runners use these).
RETRY_WAITS = (5, 20, 45)

MEAL_PROFILES = [
    {'name': 'balanced, simple cooking', 'calories': 2100, 'proteinG': 150, 'fuel': 300, 'diet': 'BALANCED', 'effort': 'SIMPLE', 'allergies': [], 'dislikes': []},
    {'name': 'barely cooks', 'calories': 2100, 'proteinG': 150, 'fuel': 300, 'diet': 'BALANCED', 'effort': 'MINIMAL', 'allergies': [], 'dislikes': []},
    {'name': 'enjoys cooking, high protein', 'calories': 2600, 'proteinG': 190, 'fuel': 350, 'diet': 'HIGH_PROTEIN', 'effort': 'ENTHUSIAST', 'allergies': [], 'dislikes': []},
    {'name': 'vegetarian', 'calories': 1900, 'proteinG': 110, 'fuel': 250, 'diet': 'VEGETARIAN', 'effort': 'SIMPLE', 'allergies': [], 'dislikes': []},
    {'name': 'dairy allergy', 'calories': 2100, 'proteinG': 150, 'fuel': 300, 'diet': 'BALANCED', 'effort': 'SIMPLE', 'allergies': ['DAIRY'], 'dislikes': []},
    {'name': 'peanut and tree nut allergy', 'calories': 2100, 'proteinG': 150, 'fuel': 300, 'diet': 'BALANCED', 'effort': 'SIMPLE', 'allergies': ['PEANUT', 'TREE_NUT'], 'dislikes': []},
    {'name': 'gluten allergy, barely cooks', 'calories': 1800, 'proteinG': 120, 'fuel': 250, 'diet': 'BALANCED', 'effort': 'MINIMAL', 'allergies': ['GLUTEN'], 'dislikes': []},
    {'name': 'egg and fish allergy', 'calories': 2300, 'proteinG': 160, 'fuel': 300, 'diet': 'HIGH_PROTEIN', 'effort': 'SIMPLE', 'allergies': ['EGG', 'FISH'], 'dislikes': []},
    {'name': 'dairy + egg + gluten allergy', 'calories': 2000, 'proteinG': 130, 'fuel': 250, 'diet': 'BALANCED', 'effort': 'SIMPLE', 'allergies': ['DAIRY', 'EGG', 'GLUTEN'], 'dislikes': []},
    {'name': 'vegetarian with soy allergy', 'calories': 1900, 'proteinG': 100, 'fuel': 250, 'diet': 'VEGETARIAN', 'effort': 'SIMPLE', 'allergies': ['SOY'], 'dislikes': []},
    {'name': 'avoids mushrooms, onions, tomatoes', 'calories': 2100, 'proteinG': 150, 'fuel': 300, 'diet': 'BALANCED', 'effort': 'SIMPLE', 'allergies': [], 'dislikes': ['mushrooms', 'onions', 'tomatoes']},
    {'name': 'small target, rest week', 'calories': 1500, 'proteinG': 100, 'fuel': 0, 'diet': 'BALANCED', 'effort': 'MINIMAL', 'allergies': ['SHELLFISH'], 'dislikes': ['cilantro']},
]
PPL_WEEK = [False, True, True, True, True, True, False]


def wilson(part, whole, z=1.96):
    """95% Wilson score interval for a proportion, as (low, high) fractions."""
    if not whole:
        return None
    p = part / whole
    centre = (p + z * z / (2 * whole)) / (1 + z * z / whole)
    margin = z * math.sqrt(p * (1 - p) / whole + z * z / (4 * whole * whole)) / (1 + z * z / whole)
    return max(0.0, centre - margin), min(1.0, centre + margin)


def pct(part, whole):
    """A rate with its count and confidence interval, e.g. "86% (54/63; 95% CI 75-92%)"."""
    if not whole:
        return 'n/a'
    low, high = wilson(part, whole)
    return f"{100 * part / whole:.0f}% ({part}/{whole}; 95% CI {100 * low:.0f}-{100 * high:.0f}%)"


def fingerprint(text):
    return hashlib.sha256(text.encode('utf-8')).hexdigest()[:12]


def git_commit():
    try:
        out = subprocess.run(['git', 'rev-parse', '--short', 'HEAD'], cwd=HERE, capture_output=True, text=True, timeout=5)
        dirty = subprocess.run(['git', 'status', '--porcelain', '--', '..'], cwd=HERE, capture_output=True, text=True, timeout=5)
        return out.stdout.strip() + ('-dirty' if dirty.stdout.strip() else '') if out.returncode == 0 else None
    except (OSError, subprocess.SubprocessError):
        return None


# ------------------------------------------------------------------ meals

SAVED_PLANS = {}


def run_meals(pause):
    real_chat = service.chat_completion
    real_violations = service.find_restriction_violations
    rows = []

    for profile in MEAL_PROFILES:
        llm_calls = []
        checks = []

        def counting_chat(*args, **kwargs):
            time.sleep(pause)
            answer = real_chat(*args, **kwargs)
            llm_calls.append(answer is not None)
            return answer

        def recording_violations(plan, allergies, dislikes):
            found = real_violations(plan, allergies, dislikes)
            checks.append(len(found))
            return found

        service.chat_completion = counting_chat
        service.find_restriction_violations = recording_violations
        rest_day = {'calories': profile['calories'], 'proteinG': profile['proteinG']}
        has_fuel = profile['fuel'] >= 50
        started = time.monotonic()
        try:
            plan, status = service.generate_weekly_meal_plan(
                rest_day, profile['fuel'], PPL_WEEK if has_fuel else [False] * 7, profile['diet'], profile['effort'],
                allergies=profile['allergies'], dislikes=profile['dislikes'],
            )
        finally:
            service.chat_completion = real_chat
            service.find_restriction_violations = real_violations
        elapsed = time.monotonic() - started

        row = {
            'profile': profile['name'], 'status': status, 'produced': plan is not None, 'llm_calls': len(llm_calls),
            'restricted': bool(profile['allergies'] or profile['dislikes']),
            # what the checker found in the model's first usable answer, before any retry
            'first_answer_violations': checks[0] if checks else None,
            'seconds': round(elapsed, 1),
        }
        if plan is not None:
            SAVED_PLANS[profile['name']] = plan
            targets = service.item_targets(rest_day, profile['fuel'])
            slot_target = {'breakfast': targets['breakfasts'], 'lunch': targets['mains'], 'dinner': targets['mains']}
            deviations = []
            protein_short = []
            ingredient_counts = []
            seen = set()
            for day in plan.values():
                for slot in ('breakfast', 'lunch', 'dinner'):
                    meal = day[slot]
                    if meal['name'] in seen:
                        continue
                    seen.add(meal['name'])
                    ingredient_counts.append(len(meal.get('ingredients', [])))
                    kcal_target, protein_target = slot_target[slot]
                    # calories and protein computed from the food table (plan_foods), not stated by the model
                    real = plan_foods.nutrition([{'food': f['food'], 'grams': f['grams']} for f in meal.get('foods', [])])
                    deviations.append(abs(real['kcal'] - kcal_target) / kcal_target)
                    protein_short.append(protein_target > 0 and real['protein'] < 0.9 * protein_target)
            # a whole day of the plan against the day's targets (rest day; training days add fuel on top)
            rest_days = [d for i, d in plan.items() if not (has_fuel and PPL_WEEK[int(i)])] or list(plan.values())
            day_kcal = [sum(m['calories'] for m in d.values()) for d in rest_days]
            day_protein = [sum(m['macros']['p'] for m in d.values()) for d in rest_days]
            row['distinct_meals'] = len(seen)
            row['median_calorie_deviation'] = round(statistics.median(deviations), 3) if deviations else None
            row['meals_within_10pct'] = sum(d <= 0.10 for d in deviations)
            row['meals_short_on_protein'] = sum(protein_short)
            row['day_calorie_deviation'] = round(statistics.median(abs(k - profile['calories']) / profile['calories'] for k in day_kcal), 3)
            row['day_protein_reached'] = round(statistics.median(p / profile['proteinG'] for p in day_protein), 2)
            row['max_ingredients'] = max(ingredient_counts) if ingredient_counts else None
            row['ingredient_limit'] = service.COOKING_EFFORTS[profile['effort']]['max_ingredients']
            row['final_violations'] = len(real_violations(plan, profile['allergies'], profile['dislikes']))
        rows.append(row)
        print(f"  {profile['name']:38} {status:16} calls={row['llm_calls']} first-answer violations={row['first_answer_violations']} {row['seconds']}s")

    produced = [r for r in rows if r['produced']]
    restricted = [r for r in rows if r['restricted'] and r['first_answer_violations'] is not None]
    deviations = [r['median_calorie_deviation'] for r in produced if r.get('median_calorie_deviation') is not None]
    unavailable = sum(1 for r in rows if r['status'] == 'llm_unavailable')
    summary = {
        'profiles': len(rows),
        'model_unavailable': unavailable,
        'valid_run': unavailable <= MAX_UNAVAILABLE_SHARE * len(rows),
        'plan_produced': pct(len(produced), len(rows)),
        'produced_on_first_call': f"{sum(1 for r in produced if r['llm_calls'] == 1)}/{len(rows)}",
        'mean_llm_calls': round(statistics.mean(r['llm_calls'] for r in rows), 2),
        'restricted_profiles_where_first_answer_broke_a_restriction': f"{sum(1 for r in restricted if r['first_answer_violations'] > 0)}/{len(restricted)}",
        'restriction_violations_in_delivered_plans': sum(r.get('final_violations', 0) for r in produced),
        # calories computed from each meal's foods and grams in the USDA table, against the meal's target
        'median_meal_calorie_deviation_from_target': f"{100 * statistics.median(deviations):.0f}%" if deviations else 'n/a',
        'meals_within_10pct_of_target': pct(sum(r['meals_within_10pct'] for r in produced), sum(r['distinct_meals'] for r in produced)),
        'meals_below_90pct_of_protein_target': pct(sum(r['meals_short_on_protein'] for r in produced), sum(r['distinct_meals'] for r in produced)),
        'median_rest_day_calorie_deviation': f"{100 * statistics.median(r['day_calorie_deviation'] for r in produced):.1f}%" if produced else 'n/a',
        'median_rest_day_protein_reached': statistics.median(r['day_protein_reached'] for r in produced) if produced else 'n/a',
        'plans_within_their_ingredient_limit': f"{sum(1 for r in produced if (r.get('max_ingredients') or 99) <= r['ingredient_limit'])}/{len(produced)}",
        'median_seconds': round(statistics.median(r['seconds'] for r in rows), 1),
    }
    print('\n=== Meal generation ===')
    if not summary['valid_run']:
        print(f'  !! INVALID RUN: the model was unavailable for {unavailable} of {len(rows)} profiles. Do not quote these numbers.')
    for key, value in summary.items():
        print(f'  {key:60} {value}')
    return {'summary': summary, 'profiles': rows}


# ------------------------------------------------------------------ self-test

def install_scripted_model():
    """A stand-in model that returns well-formed meals."""

    def item(name, kcal, n=3):
        foods = ['white rice, cooked', 'chicken breast, skinless, boneless, raw', 'broccoli, raw'][:n]
        return {'name': name, 'ingredients': [{'food': f, 'grams': 100 + i} for i, f in enumerate(foods)], 'recipe': ['Make it']}

    def scripted(messages, **kwargs):
        prompt = messages[-1]['content']
        import re
        kcal = [int(v) for v in re.findall(r'about (\d+) kcal', prompt)]
        library = {
            'breakfasts': [item('Breakfast A', kcal[0]), item('Breakfast B', kcal[0])],
            'mains': [item(f'Main {i}', kcal[1]) for i in range(4)],
            'snacks': [item('Snack A', kcal[2]), item('Snack B', kcal[2])],
        }
        if len(kcal) > 3:
            library['training_fuel'] = [item('Fuel A', kcal[3]), item('Fuel B', kcal[3])]
        return json.dumps(library)

    service.chat_completion = scripted


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--pause', type=float, default=0.0, help='seconds to wait between LLM calls')
    parser.add_argument('--self-test', action='store_true', help='run against a scripted model, without any API call')
    parser.add_argument('--save-plans', metavar='PATH', help='also write the generated meal plans to this file (the repair simulation reads them)')
    args = parser.parse_args()

    if args.self_test:
        install_scripted_model()
        label = 'self-test'
    else:
        if not service.LLM_API_KEY:
            sys.exit('Set LLM_API_KEY (or DEEPSEEK_API_KEY) first. Use --self-test to try the harness without one.')
        label = service.LLM_MODEL + (f'-thinking-{service.LLM_THINKING}' if service.LLM_THINKING else '')
    print(f'Model: {label}' + ('' if args.self_test else f' at {service.LLM_BASE_URL}'))

    results = {
        'model': label,
        'base_url': None if args.self_test else service.LLM_BASE_URL,
        'reasoning_effort': service.LLM_REASONING_EFFORT if service._send_reasoning_effort else None,
        'thinking': service.LLM_THINKING or None,
        'ran_at': time.strftime('%Y-%m-%d %H:%M:%S'),
        'git_commit': git_commit(),
        'prompt_fingerprints': {
            'meal_system': fingerprint(service.MEAL_SYSTEM_PROMPT),
        },
    }
    print('\nGenerating meal plans...')
    results['meals'] = run_meals(args.pause)
    if args.save_plans:
        with open(args.save_plans, 'w', encoding='utf-8') as f:
            json.dump({'git_commit': git_commit(), 'model': label, 'plans': SAVED_PLANS}, f, ensure_ascii=False)
        print(f'Plans written to {args.save_plans}')

    # what the run cost in calls, tokens, money and time, per task, from the same telemetry as production
    results['telemetry'] = telemetry.metrics.snapshot()['tasks']

    if not args.self_test:
        suffix = '-meals'
        valid = results['meals']['summary']['valid_run']
        results['valid_run'] = valid
        if not valid:
            suffix += '-INVALID'
        path = os.path.join(HERE, f"results-{label.replace('/', '_')}{suffix}.json")
        with open(path, 'w', encoding='utf-8') as f:
            json.dump(results, f, ensure_ascii=False, indent=2)
        print(f'\nFull results written to {path}')
        if not valid:
            sys.exit('This run is invalid (too many calls went unanswered); its numbers must not be quoted.')


if __name__ == '__main__':
    main()
