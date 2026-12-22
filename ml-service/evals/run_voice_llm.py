"""
The other way to understand voice logging: ask the language model. For comparison with the app's rules.

    export LLM_API_KEY=...
    python evals/run_voice_llm.py --set holdout2    # then: node mobile/app/evals/voice.mjs --holdout2 --model
"""
import argparse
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

PROMPT = """A workout app listens between sets. Turn what the user said into one action. Reply as JSON only.

On the screen for the next set: {screen}. Weights are in {unit}.

{{"do": one of
 "set" (they report a set they just did; give weight, reps or seconds only if said),
 "weight" (change the next set's weight; nothing done yet),
 "fix" (the set just logged was wrong; give the right values),
 "undo" (take back the set just logged),
 "pain" (something hurts; "place": knee, lower_back, shoulder, wrist, elbow, neck or hip),
 "rest" (more rest; "seconds"), "skip" (start the next set now), "next" (next exercise), "swap" (another exercise instead),
 "plan" (they ask what the next set is), "left" (they ask how many sets are left),
 "ask" (any other question), "none" (anything else: plans, memories, talk to someone else),
 "weight": number in {unit}, "reps": number, "seconds": number, "place": string,
 "sure": false if the app should ask before it logs}}

They said: {phrase}"""


def read(case):
    at = case['at']
    screen = f"{at['exercise']}, {at['weight']:g} {at['unit']} x {at['reps']}" if at['load'] == 'weight' else f"{at['exercise']}, {at['seconds']} seconds"
    started = time.time()
    for _ in range(3):
        text = service.chat_completion([{'role': 'user', 'content': PROMPT.format(screen=screen, unit=at['unit'], phrase=case['phrase'])}],
                                       max_tokens=200, temperature=0, timeout=20, json_mode=True, rate_limit_wait=20)
        try:
            heard = {k: v for k, v in json.loads(text).items() if v is not None}
            return case['phrase'], heard, time.time() - started
        except (TypeError, ValueError, AttributeError):
            started = time.time()
    return case['phrase'], {'do': 'none'}, None


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--set', default='', choices=['', 'holdout', 'holdout2', 'holdout3'])
    args = parser.parse_args()
    with open(os.path.join(HERE, f"voice_cases{'_' + args.set if args.set else ''}.json"), encoding='utf-8') as f:
        cases = json.load(f)['cases']
    with ThreadPoolExecutor(8) as pool:
        rows = list(pool.map(read, cases))
    seconds = sorted(s for _, _, s in rows if s)
    out = {'model': 'deepseek flash, thinking off', 'median_s': round(statistics.median(seconds), 2), 'p95_s': round(seconds[int(0.95 * len(seconds))], 2),
           'failed': sum(1 for r in rows if r[2] is None), 'heard': {p: h for p, h, _ in rows}}
    with open(os.path.join(HERE, f"results-voice-llm{'-' + args.set if args.set else ''}.json"), 'w', encoding='utf-8') as f:
        json.dump(out, f, ensure_ascii=False, indent=1)
        f.write('\n')
    print({k: v for k, v in out.items() if k != 'heard'})


if __name__ == '__main__':
    main()
