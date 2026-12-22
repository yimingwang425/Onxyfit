"""
Write the test phrases for voice logging: what people say to the phone between sets.

    export LLM_API_KEY=...
    python evals/make_voice_phrases.py             # evals/voice_cases.json, for tuning
    python evals/make_voice_phrases.py --holdout   # evals/voice_cases_holdout.json: read since its first run, now for tuning
    python evals/make_voice_phrases.py --holdout2  # the same, for the second
    python evals/make_voice_phrases.py --holdout3  # evals/voice_cases_holdout3.json: do not read before the run

Each case starts from what the person means (the label); the model only words it, the way a phone's speech
recognition would write it down. So the label does not depend on the parser or on who wrote it. These are
invented phrases, not recordings: they test understanding, not hearing.
"""
import argparse
import json
import os
import random
import sys
from concurrent.futures import ThreadPoolExecutor

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
os.environ.setdefault('ML_SERVICE_TOKEN', 'eval')

import app as service  # noqa: E402

LIFTS = [('barbell bench press', '杠铃卧推', [40, 60, 62.5, 70, 80, 102.5], [5, 6, 8]),
         ('goblet squat', '高脚杯深蹲', [12, 16, 20, 24], [8, 10, 12]),
         ('dumbbell row', '哑铃划船', [10, 12.5, 15, 22.5], [8, 10, 12]),
         ('leg press', '腿举', [90, 110, 120, 135], [10, 12, 15])]
PAINS = {'knee': '膝盖', 'lower_back': '腰', 'shoulder': '肩膀', 'wrist': '手腕', 'elbow': '手肘'}

STYLES = ['short and out of breath', 'a full sentence', 'casual, with a filler word or a remark',
          'numbers written as words rather than digits', 'as few words as possible', 'talking to the phone like to a training partner']


def scenarios(rng):
    """(what they mean, in words for the writer; the label)"""
    def lift():
        en, zh, weights, reps = rng.choice(LIFTS)
        w = rng.choice(weights)
        r = rng.choice(reps)
        return {'exercise': en, 'exerciseZh': zh, 'load': 'weight', 'weight': w, 'reps': r, 'unit': 'kg'}

    out = []
    for _ in range(4):
        c = lift()
        r = max(1, c['reps'] + rng.choice([-2, -1, 0, 1, 2]))
        out.append((c, f"they just did a set with {c['weight']:g} kg for {r} reps; they say both the weight and the reps", {'do': 'set', 'weight': c['weight'], 'reps': r}))
    for _ in range(2):
        c = lift()
        r = c['reps'] + rng.choice([-3, -1, 1])
        out.append((c, f"they just did {r} reps with the weight already on screen; they say only the reps, no weight", {'do': 'set', 'reps': r}))
    c = lift()
    out.append((c, 'they did the set exactly as planned; they say so without any number', {'do': 'set'}))
    c = lift()
    c['unit'], c['weight'] = 'lb', rng.choice([95, 115, 135, 185])
    out.append((c, f"they just did {c['weight']} pounds for {c['reps']} reps", {'do': 'set', 'weight': c['weight'], 'unit': 'lb', 'reps': c['reps']}))
    s = rng.choice([30, 40, 45, 60, 75, 90])
    out.append(({'exercise': 'plank', 'exerciseZh': '平板支撑', 'load': 'time', 'seconds': 45, 'unit': 'kg'},
                f'they just held it for {s} seconds in all', {'do': 'set', 'seconds': s}))
    c = lift()
    w = c['weight'] + rng.choice([2.5, 5])
    out.append((c, f'before the next set, they want its weight set to {w:g} kg; nothing is done yet', {'do': 'weight', 'weight': w}))
    c = lift()
    out.append((c, f"the set they logged a moment ago is wrong: it was {c['reps'] - 1} reps; they ask to correct it", {'do': 'fix', 'reps': c['reps'] - 1}))
    c = lift()
    place = rng.choice(list(PAINS))
    out.append((c, f"their {place.replace('_', ' ')} ({PAINS[place]}) hurts from that set", {'do': 'pain', 'place': place}))
    n = rng.choice([30, 60])
    for text, label in [
        (f'they want {n} more seconds of rest', {'do': 'rest', 'seconds': n}),
        ('they want to end the rest now and start the next set', {'do': 'skip'}),
        ('they want to move on to the next exercise', {'do': 'next'}),
        ('the equipment is taken; they want a different exercise instead', {'do': 'swap'}),
        ('they want to take back the set that was just logged', {'do': 'undo'}),
        ('they ask what the next set is: how heavy and how many', {'do': 'plan'}),
        ('they ask how many sets are left of this exercise', {'do': 'left'}),
        ('they ask a technique question about this exercise, mentioning a number of kilos or reps', {'do': 'ask'}),
        ('they ask what to eat after this workout', {'do': 'ask'}),
        ('they are talking to a friend about something else (work, music, dinner plans), with a number in it, and the phone overheard', {'do': 'none'}),
        ('they say how many they plan to do in the set they are about to start; it is not done yet', {'do': 'none'}),
        ('they say how much they lifted last week, just as a remark', {'do': 'none'}),
    ]:
        out.append((lift(), text, label))
    return out


PROMPT = """You write test phrases for a workout app that listens between sets. Write what ONE person says out loud, exactly as a phone's speech recognition would write it down: no quotes, little or no punctuation, everyday words.

Exercise: {exercise}. On screen for this set: {plan}.
Meaning: {meaning}.
Language: {language}
Style: {style}.

The phrase must carry that meaning, with the same numbers, clearly enough that someone who hears only the phrase and sees the screen would understand it the same way (for example, that a set is done, or that it is not done yet). Add no other numbers unless the meaning asks for one. Reply as JSON: {{"phrase": "..."}}"""


def write(case):
    plan = f"{case['at'].get('weight')} {case['at']['unit']} x {case['at'].get('reps')} reps" if case['at']['load'] == 'weight' else '45 seconds'
    prompt = PROMPT.format(exercise=case['at']['exerciseZh' if case['lang'] == 'zh' else 'exercise'], plan=plan, meaning=case['means'],
                           language='Mainland Chinese, spoken Mandarin' if case['lang'] == 'zh' else 'English', style=case['style'])
    for _ in range(4):
        text = service.chat_completion([{'role': 'user', 'content': prompt}], max_tokens=600, temperature=1.0, timeout=30, json_mode=True, rate_limit_wait=20)
        try:
            return dict(case, phrase=json.loads(text)['phrase'].strip())
        except (TypeError, ValueError, KeyError):
            continue
    raise SystemExit('The model gave no phrase for: ' + case['means'])


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--holdout', action='store_true', help='the first holdout, read since: now for tuning')
    parser.add_argument('--holdout2', action='store_true', help='the second, also read since')
    parser.add_argument('--holdout3', action='store_true', help='a fresh one')
    args = parser.parse_args()
    rng = random.Random(20261225 if args.holdout3 else 20261224 if args.holdout2 else 20261223 if args.holdout else 20261222)
    cases = []
    for lang in ('zh', 'en'):
        for _ in range(6 if args.holdout or args.holdout2 or args.holdout3 else 3):
            for at, means, label in scenarios(rng):
                cases.append({'lang': lang, 'at': at, 'means': means, 'style': rng.choice(STYLES), 'label': label})
    with ThreadPoolExecutor(6) as pool:
        cases = list(pool.map(write, cases))
    seen, unique = set(), []
    for c in cases:
        key = (c['phrase'], json.dumps(c['label'], sort_keys=True))
        if key not in seen:
            seen.add(key)
            unique.append(c)
    name = 'voice_cases_holdout3.json' if args.holdout3 else 'voice_cases_holdout2.json' if args.holdout2 else 'voice_cases_holdout.json' if args.holdout else 'voice_cases.json'
    with open(os.path.join(HERE, name), 'w', encoding='utf-8') as f:
        json.dump({'cases': unique}, f, ensure_ascii=False, indent=1)
        f.write('\n')
    print(name, len(unique), 'phrases')


if __name__ == '__main__':
    main()
