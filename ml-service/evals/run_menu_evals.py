"""
Evaluate what the app recommends ordering, on dishes whose real calories and protein are known.

    export LLM_API_KEY=...   # LLM_BASE_URL and LLM_MODEL as for the service
    python evals/run_menu_evals.py                                   # dev menus, for tuning
    python evals/run_menu_evals.py --cases menu_cases_holdout.json   # other restaurants: quote this, never tune on it
    python evals/run_menu_evals.py --read                            # reading rendered menu photos, English and Chinese
    python evals/run_menu_evals.py --self-test                       # no API calls: checks the harness

Two questions, in this order of importance:

  the choice   Given a menu and what is left for this meal, is the dish the app picks a good one by
               its REAL numbers? Scored with the app's own misfit (0 fits; over budget and short of
               protein count most) for four ways of choosing one dish:
                 app      the service: every dish sized, then the search
                 direct   the general-chatbot way: the same model gets the menu and the budget and picks
                 random   the average over the menu
                 best     the best dish there is, knowing the real numbers
               "Good" means a real misfit of at most GOOD.
  the numbers  Calorie and protein error per dish.

Limits: the chains' menus are public, so the model may know some of these dishes by heart; that helps
"direct" and "app" alike. Changes ("half the rice") are not scored, since nobody published their numbers.
"""
import argparse
import json
import os
import random
import statistics
import sys
import time
from concurrent.futures import ThreadPoolExecutor

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
os.environ.setdefault('ML_SERVICE_TOKEN', 'eval')

import app as service  # noqa: E402
import menu  # noqa: E402
import telemetry  # noqa: E402
from run_evals import MAX_UNAVAILABLE_SHARE, RETRY_WAITS, fingerprint, git_commit, pct  # noqa: E402

GOOD = 0.25

DIRECT_PROMPT = """I'm tracking what I eat. For this meal I have about {kcal} kcal left and want about {protein} g of protein. Which one item from this menu should I order?

{menu}

Answer with JSON only: {{"choice": number of the item, "kcal": your estimate, "proteinG": your estimate}}"""


def with_retries(fn, waits):
    result = fn()
    for wait in waits:
        if result is not None:
            break
        time.sleep(wait)
        result = fn()
    return result


def direct_choice(llm, dishes, budget, waits):
    lines = '\n'.join(f"{i + 1}. {d['name']}" for i, d in enumerate(dishes))
    prompt = DIRECT_PROMPT.format(kcal=budget['kcal'], protein=budget['proteinG'], menu=lines)
    content = with_retries(lambda: llm([{'role': 'user', 'content': prompt}]), waits)
    data = menu._json(content) or {}
    n = menu._number(data.get('choice'), 1, len(dishes))
    return int(n) - 1 if n is not None else None


def run_case(llm, case, waits):
    started = time.monotonic()
    named = [{'name': d['name']} for d in case['dishes']]

    def ask():
        dishes, reached = menu.work_out(llm, named)
        return dishes if reached else None
    found = with_retries(ask, waits) or [None] * len(named)
    seconds = round(time.monotonic() - started, 2)
    rows = [{**truth, 'app': {k: d[k] for k in ('kcal', 'proteinG', 'type', 'allergens')} if d else None,
             'foods': [(f['food'], f['grams'], f['role'], f['source']) for f in d['foods']] if d else None}
            for truth, d in zip(case['dishes'], found)]
    choices = []
    for budget in case['budgets']:
        real = [menu.misfit(r['kcal'], r['proteinG'], budget) for r in rows]
        known = [(menu.misfit(r['app']['kcal'], r['app']['proteinG'], budget), i) for i, r in enumerate(rows) if r['app']]
        picked = min(known)[1] if known else None
        direct = direct_choice(llm, case['dishes'], budget, waits)
        choices.append({'budget': budget, 'app': picked, 'direct': direct,
                        'misfit': {'app': real[picked] if picked is not None else None,
                                   'direct': real[direct] if direct is not None else None,
                                   'random': statistics.mean(real), 'best': min(real)},
                        'random_good': sum(m <= GOOD for m in real) / len(real)})
    return {'menu': case['menu'], 'seconds': seconds, 'dishes': rows, 'choices': choices}


def _ci(values, stat=statistics.median, seed=7, rounds=2000):
    rng = random.Random(seed)
    draws = sorted(stat([rng.choice(values) for _ in values]) for _ in range(rounds))
    return draws[int(0.025 * rounds)], draws[int(0.975 * rounds)]


def report(results):
    rows = [r for c in results for r in c['dishes']]
    choices = [c for r in results for c in r['choices']]
    missing = sum(r['app'] is None for r in rows)
    invalid = missing > MAX_UNAVAILABLE_SHARE * len(rows)
    out = {'dishes': len(rows), 'choices': len(choices), 'dishes_without_answer': missing, 'valid': not invalid}

    print(f"\nThe choice: {len(choices)} meals to order for, real misfit of the dish picked (0 fits)")
    for who in ('app', 'direct', 'random', 'best'):
        got = [c['misfit'][who] for c in choices]
        # no answer is no recommendation: as bad as picking blind
        got = [c['misfit']['random'] if m is None else m for m, c in zip(got, choices)]
        low, high = _ci(got, statistics.mean)
        good = sum(m <= GOOD for m in got)
        share = f"{100 * statistics.mean(c['random_good'] for c in choices):.0f}%" if who == 'random' else pct(good, len(got))
        out[who] = {'mean_misfit': round(statistics.mean(got), 3), 'ci': [round(low, 3), round(high, 3)], 'good': share}
        print(f"  {who:7} mean {statistics.mean(got):.3f} (95% CI {low:.3f}-{high:.3f})   good: {share}")
    better = sum(1 for c in choices if c['misfit']['app'] is not None and c['misfit']['direct'] is not None and c['misfit']['app'] < c['misfit']['direct'] - 1e-9)
    worse = sum(1 for c in choices if c['misfit']['app'] is not None and c['misfit']['direct'] is not None and c['misfit']['app'] > c['misfit']['direct'] + 1e-9)
    out['app_vs_direct'] = {'better': better, 'worse': worse, 'same': len(choices) - better - worse}
    print(f"  app against direct: better {better}, worse {worse}, same {len(choices) - better - worse}")

    known = [r for r in rows if r['app']]
    print(f"\nThe numbers: {len(known)}/{len(rows)} dishes answered")
    errors = [abs(r['app']['kcal'] - r['kcal']) / r['kcal'] for r in known]
    low, high = _ci(errors)
    bias = statistics.median((r['app']['kcal'] - r['kcal']) / r['kcal'] for r in known)
    out['kcal'] = {'median_error': round(statistics.median(errors), 3), 'ci': [round(low, 3), round(high, 3)], 'bias': round(bias, 3)}
    print(f"  calories: median error {100 * statistics.median(errors):.0f}% (CI {100 * low:.0f}-{100 * high:.0f}), median bias {100 * bias:+.0f}%")
    protein = [abs(r['app']['proteinG'] - r['proteinG']) / r['proteinG'] for r in known if r['proteinG'] >= 5]
    out['protein_median_error'] = round(statistics.median(protein), 3)
    print(f"  protein: median error {100 * statistics.median(protein):.0f}%")
    ratios = sorted(r['kcal'] / r['app']['kcal'] for r in known if r['app']['kcal'])
    tenth, ninetieth = ratios[int(0.1 * len(ratios))], ratios[int(0.9 * len(ratios))]
    low, high = menu.CALORIE_RANGE
    covered = sum(low <= x <= high for x in ratios)
    out['range'] = {'p10': round(tenth, 2), 'p90': round(ninetieth, 2), 'covered': pct(covered, len(ratios))}
    print(f"  true/estimated: 10th {tenth:.2f}, 90th {ninetieth:.2f}; inside the range shown ({low}-{high}): {pct(covered, len(ratios))}")
    seconds = [r['seconds'] for r in results]
    out['seconds_median'] = statistics.median(seconds)
    if invalid:
        print('\nINVALID: too many dishes got no answer; do not quote this run.')
    return out


# ------------------------------------------------------------------ reading a photo

READ_MENUS = {
    'zh': ['兰州牛肉面', '黄焖鸡米饭', '宫保鸡丁盖饭', '番茄炒蛋', '麻婆豆腐', '清炒时蔬', '酸辣土豆丝', '红烧肉套餐', '水煮牛肉', '蒜蓉粉丝虾', '凉拌黄瓜', '猪肉白菜水饺（15个）',
           '扬州炒饭', '紫菜蛋花汤', '白米饭', '冰豆浆'],
    'en': ['Grilled Salmon Bowl', 'Chicken Caesar Wrap', 'Beef Pho (large)', 'Pad Thai with Shrimp', 'Margherita Pizza 12"', 'Turkey Club Sandwich', 'Lentil Soup', 'Greek Salad', 'Steak Frites',
           'Veggie Burger', 'Hainanese Chicken Rice', 'Nasi Lemak', 'Sweet Potato Fries', 'Iced Latte', 'Sparkling Water', 'Tiramisu'],
}
FONTS = ['/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc']


def render(names, seed, hard):
    """A menu photo as base64 JPEG: two columns with prices; hard: tilted, darker, blurred, smaller."""
    import base64
    import io
    from PIL import Image, ImageDraw, ImageEnhance, ImageFilter, ImageFont
    rng = random.Random(seed)
    font, title = ImageFont.truetype(FONTS[0], 30), ImageFont.truetype(FONTS[0], 54)
    image = Image.new('RGB', (1200, 900), (250, 244, 232))
    draw = ImageDraw.Draw(image)
    draw.text((430, 40), 'MENU 菜单', font=title, fill=(120, 30, 20))
    for i, name in enumerate(names):
        x, y = 60 + 580 * (i % 2), 160 + 85 * (i // 2)
        draw.text((x, y), name, font=font, fill=(40, 30, 30))
        draw.text((x + 450, y), str(rng.randrange(8, 60)), font=font, fill=(150, 40, 30))
    if hard:
        image = image.rotate(rng.choice([-6, 5]), expand=True, fillcolor=(70, 60, 55))
        image = ImageEnhance.Brightness(image).enhance(0.55).filter(ImageFilter.GaussianBlur(1.6)).resize((900, 700))
    buffer = io.BytesIO()
    image.save(buffer, 'JPEG', quality=80)
    return base64.b64encode(buffer.getvalue()).decode()


def run_read(llm):
    squash = lambda s: ''.join(ch for ch in s.lower() if ch.isalnum())  # noqa: E731
    out = {}
    for lang, names in READ_MENUS.items():
        for hard in (False, True):
            started = time.monotonic()
            found, _ = menu._read(llm, menu.read_messages(render(names, 1, hard)), None, 2)
            read = [squash(d['name']) for d in (found or {}).get('dishes', [])]
            hits = sum(squash(n) in read for n in names)
            extra = [d for d in read if d not in {squash(n) for n in names}]
            out[f'{lang}{"-hard" if hard else ""}'] = {'found': hits, 'of': len(names), 'not_on_menu': len(extra)}
            print(f"  {lang} {'tilted, dark, blurred' if hard else 'clean':22} {hits}/{len(names)} names exact, {len(extra)} not on the menu {extra[:4]}  {time.monotonic() - started:.1f}s")
    return out


# ------------------------------------------------------------------ running

def scripted(messages):
    """Stands in for the model: every dish is rice and chicken, and the first dish is the choice."""
    system = messages[0]['content']
    count = len(messages[-1]['content'].split('\n'))
    if system == menu.SIZE_PROMPT:
        return json.dumps({'dishes': [[n + 1, 500, 40] for n in range(count)]})
    if system == menu.BREAK_DOWN_PROMPT:
        return json.dumps({'dishes': [{'n': n + 1, 'type': 'main', 'allergens': [], 'foods': [
            {'f': 'white rice, cooked', 'g': 200, 'r': 'staple'},
            {'f': 'chicken breast, skinless, boneless, cooked', 'g': 120, 'r': 'protein'}]} for n in range(count)]})
    return json.dumps({'choice': 1, 'kcal': 500, 'proteinG': 30})


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--cases', default='menu_cases.json')
    parser.add_argument('--self-test', action='store_true')
    parser.add_argument('--read', action='store_true')
    parser.add_argument('--workers', type=int, default=14)
    parser.add_argument('--out')
    args = parser.parse_args()
    if args.read:
        print('Reading rendered menus:')
        run_read(service._menu_llm)
        return
    llm = scripted if args.self_test else service._menu_llm
    with open(os.path.join(HERE, args.cases), encoding='utf-8') as f:
        data = json.load(f)
    waits = () if args.self_test else RETRY_WAITS
    with telemetry.generation('menu_eval') as gen, ThreadPoolExecutor(max_workers=args.workers) as pool:
        results = list(pool.map(lambda c: run_case(llm, c, waits), data['cases']))
        gen.finish('ok')
    summary = report(results)
    if args.self_test:
        assert summary['valid'] and summary['dishes'] == sum(len(c['dishes']) for c in data['cases'])
        assert summary['best']['mean_misfit'] <= summary['app']['mean_misfit']
        print('\nSelf-test passed.')
        return
    name = args.out or f"results-menu-{service.LLM_MODEL}{'-holdout' if 'holdout' in args.cases else ''}{'' if summary['valid'] else '-INVALID'}.json"
    with open(os.path.join(HERE, name), 'w', encoding='utf-8') as f:
        json.dump({'model': service.LLM_MODEL, 'thinking': service.LLM_THINKING, 'commit': git_commit(), 'cases': args.cases,
                   'prompt': fingerprint(menu.SIZE_PROMPT + menu.BREAK_DOWN_PROMPT), 'summary': summary, 'results': results}, f, ensure_ascii=False, indent=1)
    print('\nWritten to evals/' + name)


if __name__ == '__main__':
    main()
