"""
Puts squad transcripts into one self-contained page to watch, played by the app's own player:
python evals/make_squad_page.py results.json [more.json] out.html (needs mobile/app/node_modules)
"""
import json
import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
APP = os.path.join(HERE, '..', '..', 'mobile', 'app')
KEEP = ('who', 'form', 'stage', 'say', 'options', 'on', 'forfeit', 'keep', 'board', 'thought', 'steps')


def player():
    entry = "export { Clip } from './stage'; export { portrait } from './rig';"
    return subprocess.run([os.path.join(APP, 'node_modules', '.bin', 'esbuild'), '--bundle', '--format=iife', '--global-name=Squad', '--loader=ts'],
                          input=entry, cwd=os.path.join(APP, 'src', 'app', 'squad'), capture_output=True, text=True, check=True).stdout


def main(*sources, out):
    games = [g for s in sources for d in [json.load(open(s, encoding='utf-8'))] for g in d.get('games', [d])]
    data = [{'partners': g['partners'], 'user': g['user'], 'scenes': [
        {'when': s['when'], 'kind': s['kind'], 'mood': s.get('mood'), 'beats': [{k: b[k] for k in KEEP if b.get(k)} for b in s['beats']]} for s in g['scenes']]} for g in games]
    page = open(os.path.join(HERE, 'squad_page.html'), encoding='utf-8').read()
    with open(out, 'w', encoding='utf-8') as f:
        f.write(page.replace('/*PLAYER*/', player().replace('</script', '<\\/script')).replace('/*DATA*/', json.dumps(data, ensure_ascii=False).replace('<', '\\u003c')))


if __name__ == '__main__':
    main(*sys.argv[1:-1], out=sys.argv[-1])
