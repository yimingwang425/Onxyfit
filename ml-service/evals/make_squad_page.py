"""Puts squad transcripts into one self-contained page to watch: python evals/make_squad_page.py results.json [more.json] out.html"""
import json
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
KEEP = ('who', 'form', 'move', 'prop', 'stage', 'say', 'options', 'on', 'forfeit', 'board', 'thought')


def week_of(scene):
    return int(re.search(r'第 (\d)', scene['when']).group(1))


def main(*sources, out):
    games = [g for s in sources for g in json.load(open(s, encoding='utf-8'))['games']]
    data = [{'partners': g['partners'], 'user': g['user'], 'scenes': [
        {'when': s['when'], 'kind': s['kind'], 'week': week_of(s), 'mood': s.get('mood'), 'kept': s.get('kept'), 'briefs': s.get('briefs'),
         'newDay': s['kind'] == 'before', 'beats': [{k: b[k] for k in KEEP if b.get(k)} for b in s['beats']]} for s in g['scenes']]} for g in games]
    page = open(os.path.join(HERE, 'squad_page.html'), encoding='utf-8').read()
    with open(out, 'w', encoding='utf-8') as f:
        f.write(page.replace('/*DATA*/', json.dumps(data, ensure_ascii=False).replace('<', '\\u003c')))


if __name__ == '__main__':
    main(*sys.argv[1:-1], out=sys.argv[-1])
