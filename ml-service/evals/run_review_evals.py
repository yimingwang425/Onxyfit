"""
Measures the weekly review's one model call (review.py): does it find the coach's note that explains a
pattern in the logs, and leave alone the notes that don't?

  LLM_API_KEY=... python evals/run_review_evals.py             # dev: for tuning
  LLM_API_KEY=... python evals/run_review_evals.py --holdout2  # other notes: run once

Each case is one pattern and one note, with the answer written down beforehand; {d} is the day the
pattern is about. The notes that must not be linked name the right day, since code drops the others.

The bar, set before the holdout was run: at most 5% of the notes that explain nothing are linked, and
at least 80% of those that do are found. A wrong link is worse than none: the review is complete without.

results-review-holdout-v1.json is from the first version, in which the model retold the week. A model
as judge passed all 100 of its texts; read by hand, 10 were wrong.
"""
import argparse
import json
import os
import sys
import time
from concurrent.futures import ThreadPoolExecutor

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
import app as service  # noqa: E402
import review  # noqa: E402

DAYS = [('Monday', '周一'), ('Wednesday', '周三'), ('Friday', '周五'), ('Tuesday', '周二'), ('Thursday', '周四')]
NUMBER = {'Monday': 1, 'Tuesday': 2, 'Wednesday': 3, 'Thursday': 4, 'Friday': 5}

# pattern -> whether the note explains it -> [(English, Chinese)]
SETS = {
    'dev': {
        'missed_weekday': {
            True: [('Works late on {d}s', '{d}经常加班'), ('{d}s are chaotic with the kids', '{d}要接送孩子，特别忙'), ('Has choir practice on {d} evenings', '{d}晚上有合唱排练'),
                   ('Travels for work every {d}', '每{d}都要出差'), ('Usually out with colleagues on {d}s', '{d}一般和同事聚餐')],
            False: [('Likes training legs on {d}s', '喜欢{d}练腿'), ('Weighs in on {d} mornings', '{d}早上称体重'), ('{d}s are quiet, plenty of time', '{d}比较闲，时间多'),
                    ('Had a dentist appointment last {d}', '上{d}去看了牙医'), ('Was born on a {d}', '生日那天是{d}'), ('Gets the groceries delivered on {d}s', '{d}超市送菜上门')]},
        'weekend_over': {
            True: [('Eats out with friends most weekends', '周末一般和朋友在外面吃'), ('Big family dinner every Sunday', '每周日全家一起吃大餐'), ('Has a few beers on Saturdays', '周六会喝几杯啤酒')],
            False: [('Meal preps on Sundays', '周日会备好一周的饭'), ('Sleeps in at weekends', '周末喜欢睡懒觉'), ('Prefers long runs on Saturdays', '喜欢周六跑长距离'), ('Works weekends in May', '五月份周末要上班')]},
        'weekend_under': {
            True: [('Skips breakfast and lunch at weekends because of long shifts', '周末上长班，常常顾不上吃饭')],
            False: [('Weekend brunch with a big group is a tradition', '周末大家一起吃丰盛的早午餐是传统')]},
    },
    'holdout2': {
        'missed_weekday': {
            True: [('Band rehearsal on {d} nights', '{d}晚上有乐队排练'), ('Has evening class every {d}', '每{d}晚上要上夜校'), ('Weekly report is due on {d}s, stays at the office', '{d}要赶周报，走得很晚'),
                   ('Drives to see their parents on {d}s after work', '{d}下班后开车回爸妈家'), ('Night shift on {d}s', '{d}上夜班'), ('The gym is packed on {d}s and they hate it', '{d}健身房人太多，不爱去'),
                   ('Alone with the baby on {d}s', '{d}一个人带娃'), ('Always exhausted on {d}s after the long commute', '{d}通勤最久，回家就累瘫了')],
            False: [('{d} is their favourite day to work out', '最喜欢在{d}锻炼'), ('Works from home on {d}s, so {d}s are flexible', '{d}在家办公，时间很灵活'), ('Buys fish at the market on {d}s', '{d}去市场买鱼'),
                    ('Started this plan on a {d}', '是在{d}开始这个计划的'), ('Used to work late on {d}s, not any more', '以前{d}加班，现在不用了'), ('Wants a reminder on {d}s', '希望{d}收到提醒'),
                    ('Has a flight next {d}', '下{d}要坐飞机'), ('Eats vegetarian on {d}s', '{d}吃素'), ('Puts the bins out on {d}s', '{d}要倒垃圾')]},
        'weekend_over': {
            True: [('Sunday lunch at the in-laws, always several courses', '周日中午固定去岳父母家，一桌子菜'), ('Goes for hotpot on Saturdays', '周六固定吃火锅'), ('Bakes with the kids every weekend', '每个周末和孩子一起烤蛋糕'),
                   ('Goes drinking with old classmates on Saturday nights', '周六晚上和老同学喝酒'), ('Orders takeaway all weekend', '周末基本都点外卖')],
            False: [('Goes to church on Sundays', '周日去教堂'), ('Cleans the flat on Saturdays', '周六打扫屋子'), ('Eats lighter at weekends', '周末吃得比较清淡'), ('Weighs in on Sunday mornings', '周日早上称体重'),
                    ('Is moving house this Saturday', '这周六搬家'), ('Plays football on Saturdays', '周六踢足球')]},
        'weekend_under': {
            True: [('Hikes all day at weekends and only takes snacks', '周末整天爬山，只带点零食'), ('Gets up past noon at weekends and skips a meal', '周末睡到中午，少吃一顿')],
            False: [('Goes to all-you-can-eat buffets at weekends', '周末去吃自助餐'), ('Reads a lot at weekends', '周末喜欢看书')]},
    },
}


def cases(name):
    found = []
    for code, answers in SETS[name].items():
        for fits, notes in answers.items():
            for i, pair in enumerate(notes):
                for lang in (0, 1):
                    day = DAYS[(i + lang) % len(DAYS)]
                    pattern = {'code': code, 'day': NUMBER[day[0]]} if code == 'missed_weekday' else {'code': code}
                    found.append((fits, {'patterns': [pattern], 'userNotes': [pair[lang].format(d=day[lang])]}))
    return found


def run(case):
    fits, facts = case
    started = time.time()
    link, status = review.link(service._review_llm, facts)
    return {'fits': fits, 'linked': link is not None, 'status': status, 'asked': bool(review.candidates(facts)), 'seconds': round(time.time() - started, 2), **facts}


def main():
    p = argparse.ArgumentParser()
    p.add_argument('--holdout2', action='store_true')
    name = 'holdout2' if p.parse_args().holdout2 else 'dev'
    with ThreadPoolExecutor(6) as pool:
        rows = list(pool.map(run, cases(name)))
    fit, none = [r for r in rows if r['fits']], [r for r in rows if not r['fits']]
    summary = {
        'cases': len(rows), 'failed': sum(r['status'] in ('unavailable', 'rejected') for r in rows),
        'explain': len(fit), 'found': sum(r['linked'] for r in fit),
        'explain_nothing': len(none), 'linked_wrongly': sum(r['linked'] for r in none),
        'median_seconds': sorted(r['seconds'] for r in rows)[len(rows) // 2],
    }
    print(json.dumps(summary, indent=1))
    for r in rows:
        if r['linked'] != r['fits'] or not r['asked']:
            print('MISSED' if r['fits'] else 'WRONG' if r['linked'] else 'not asked', r['status'], r['asked'], r['patterns'], r['userNotes'])
    with open(os.path.join(HERE, f'results-review-{name}.json'), 'w', encoding='utf-8') as out:
        json.dump({'ran_at': time.strftime('%Y-%m-%d'), 'summary': summary, 'rows': rows}, out, ensure_ascii=False, indent=1)


if __name__ == '__main__':
    main()
