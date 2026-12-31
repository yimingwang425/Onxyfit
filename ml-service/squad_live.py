"""
The squad in the app: squad.py's agents, for a real user.

In a conversation and on the first day the words come first and the picture follows: draw() turns a message's stage direction into
steps while the user is already reading it. Everywhere else a beat arrives with its steps.

The backend owns the data and decides when anybody may speak at all (quiet hours, how often, muted: see
SquadService). It calls step() with what is true today, the thread so far and the agents' memory, and gets
back one round of messages and the memory to store. While 'more' is true it calls again with those messages
added, so that they reach the phone one after another, as they do in any chat.

A message the user typed is read for signs of danger first (distress.py). When there are any, nobody
answers in character: the caller gets the kind of danger and shows fixed words.
"""
import json
import random

import distress
import squad

KINDS = ('chat', 'direct', 'soon', 'arrived', 'after', 'rest', 'missed', 'away', 'hello')
ROOM = 30
DEAL = {'zh': ['一言为定', '这次算了'], 'en': ['Deal', 'Not this time']}
MISSED = {'zh': squad.MISSED, 'en': "No training last time, and that's fine: the plan still holds. How you pick it up again is up to you."}
MISSED_OPTIONS = {'zh': ['下次照常', '来个短的', '这次跳过'], 'en': ['Next one as planned', 'A short one', 'Skip this one']}
# How much of itself an agent carries from one day to the next
KEEP = {'shelf': 24, 'arrivals': 5, 'diary': 24, 'moves': 8, 'things': 12, 'lines': 40, 'stages': 20, 'forms': 60}


def memory_of(state):
    partners = {p: {**me, **{k: me[k][-n:] for k, n in KEEP.items()}} for p, me in state['partners'].items()}
    # whoever is not talking now, in an earlier squad perhaps, keeps what they had
    return {'partners': {**state.get('others', {}), **partners}, 'briefs': state['briefs'], 'bet': state['bet'], 'coach_lines': state['coach_lines'][-40:]}


def state_from(body):
    # somebody from an earlier squad talks with the user alone
    here = list(dict.fromkeys(p for p in (*body['partners'], body.get('with'), (body.get('beat') or {}).get('who')) if p in squad.PARTNERS))
    state = squad.new_state(here, {**(body.get('dossier') or {}), 'training': (body.get('history') or [])[-9:]}, body.get('private') or ())
    kept = body.get('memory') if isinstance(body.get('memory'), dict) else {}
    for p, me in (kept.get('partners') or {}).items():
        if p in state['partners'] and isinstance(me, dict):
            state['partners'][p].update({k: v for k, v in me.items() if k in state['partners'][p]})
    state['others'] = {p: me for p, me in (kept.get('partners') or {}).items() if p not in state['partners'] and isinstance(me, dict)}
    state['bet'] = kept.get('bet') if (kept.get('bet') or {}).get('who') in state['partners'] else None
    state['briefs'], state['coach_lines'] = kept.get('briefs') or {}, kept.get('coach_lines') or []
    for b in body.get('room') or []:  # a picture is made after its words, and kept with them
        if b.get('steps') and b['who'] in state['partners']:
            did, moves = squad.squad_stage.main_verbs(b['steps'], b['who']), state['partners'][b['who']]['moves']
            if did not in moves:
                moves.append(did)
                state['partners'][b['who']]['things'] += squad.squad_stage.things_used(b['steps'], b['who'])
    state['lang'] = 'en' if body.get('lang') == 'en' else 'zh'
    return state


def reps_filled(log):
    return min(log['reps']) >= log['target'] if log.get('reps') else False


def _last(log):
    return f"{log['last']['weight']} {'/'.join(map(str, log['last']['reps']))}次" if log.get('last') else None


def noticed(logs, short=False):
    """Small true things about today's training that are worth a friend's remark."""
    found = []
    for e in logs:
        reps, old = e['reps'], e.get('last')
        if old and e.get('kg') and old.get('kg'):
            if e['kg'] > old['kg']:
                found.append(f"{e['name']}比上次重了，{old['weight']}到{e['weight']}")
            elif e['kg'] == old['kg'] and len(reps) == len(old['reps']) and reps[-1] > old['reps'][-1]:
                found.append(f"{e['name']}最后一组上次停在第 {old['reps'][-1]} 次，今天到了第 {reps[-1]} 次")
        if len(set(reps)) == 1 and len(reps) > 2:
            found.append(f"{e['name']}{len(reps)}组次数一次没掉")
    if short:
        found.append('时间很紧，还是来了')
    return found[:4]


def partner_logs(who, logs, seed):
    """The partner trained the same session at its own strength. Simulated, and the coach knows it."""
    p, rng = squad.PARTNERS[who], random.Random(f'{seed}-{who}')
    tires = {'milo': 1.4, 'rhea': 0.3, 'juno': 0.9, 'kai': 0.5, 'noa': 0.8}[who]
    out = {}
    for e in logs:
        reps, tired = [], 0
        for _ in range(squad.noa_sets(seed, e['name'], len(e['reps'])) if who == 'noa' else len(e['reps'])):
            tired += rng.random() * tires
            reps.append(max(1, e['target'] - int(tired)))
        kg = e.get('kg') and max(2, round(e['kg'] * p['strength'] / 2.5) * 2.5 if e['kg'] >= 20 else round(e['kg'] * p['strength']))
        out[e['name']] = {'weight': f'{kg:g}公斤' if kg else '自重', 'reps': reps, 'filled': min(reps) >= e['target'], 'short': squad.short_by(reps, e['target'])}
    if who == 'noa':
        out['note'] = squad.noa_note({e: len(d['reps']) for e, d in out.items()})
    if who == 'kai':
        out['note'] = '每次下放都数 3 秒'
    return out


def _bettable(session, due):
    return [{'exercise': e['name'], 'due': due, 'zh': f"{due}{e['name']}{e['sets']}组都做满{e['reps']}次"} for e in (session or {}).get('exercises') or [] if e.get('reps')][:4]


def scene_from(body, state):
    kind, today, nxt, logs = body['kind'], body.get('today'), body.get('next'), body.get('logs') or []
    room = [{k: v for k, v in b.items() if k != 'steps'} for b in body.get('room') or []][-ROOM:]
    since = min(len(room), max(0, int(body.get('since') or 0)))
    state['room'] = room
    scene = {'kind': kind, 'when': body.get('when') or '', 'mood': body.get('mood'), 'season': body.get('season'), 'beats': room[len(room) - since:], 'history': body.get('history') or [],
             'today': {'session': today['session'], 'done': bool(today.get('done')), 'plan': {e['name']: f"{e.get('weight') or ''}{e['sets']}组×{e.get('reps') or ''}次" for e in today.get('exercises') or []}} if today else '休息日',
             'next': {'when': nxt.get('when'), 'session': nxt['session'], 'loads': {e['name']: e.get('weight') or '自重' for e in nxt.get('exercises') or []}} if nxt else None}
    scene['past'] = [p for p in body.get('past') or [] if isinstance(p, dict) and p.get('partners')]
    if kind == 'direct' and body.get('with') not in body['partners']:
        # not in the squad, so not told what the user trains
        scene.update(former=True, today=None, next=None, history=[], season=None, mood=None)
    if kind == 'after':
        scene['noticed'] = noticed(logs, body.get('mood') == 'short')
        scene['logs'] = {'user': {e['name']: {'weight': e['weight'], 'reps': e['reps'], 'target': f"{len(e['reps'])}组×{e['target']}次", 'filled': reps_filled(e), **({'short': squad.short_by(e['reps'], e['target'])} if e.get('reps') else {}), **({'last': _last(e)} if e.get('last') else {})} for e in logs},
                         **{p: partner_logs(p, logs, body.get('seed')) for p in state['partners']}}
        scene['bettable'] = _bettable(nxt, (nxt or {}).get('when') or '下次') if body.get('mood') != 'quiet' else []
    elif kind in ('chat', 'arrived') and today and not today.get('done') and body.get('mood') != 'quiet':
        scene['bettable'] = _bettable(today, '今天')
    elif kind == 'chat' and nxt:
        scene['bettable'] = _bettable(nxt, nxt.get('when') or '下次')
    if kind == 'arrived':
        scene['written'] = len(body.get('spoke') or ())
    if kind == 'arrived' and body.get('trainHour') is not None:
        scene['usual'] = f"平时大约 {body['trainHour']} 点练"
    return scene


def settle(scene, state, logs):
    """A bet the user agreed to is decided by what they logged. Only a win is ever mentioned."""
    bet = state['bet']
    if not bet:
        return
    if not bet.get('agreed'):
        state['bet'] = None
        return
    log = next((e for e in logs if e['name'] == bet.get('exercise')), None)
    if log is None:
        # another session, or the exercise was swapped: it may still come, but not forever
        bet['waited'] = bet.get('waited', 0) + 1
        if bet['waited'] > 2:
            state['bet'] = None
        return
    name, won = squad.PARTNERS[bet['who']]['zh'], reps_filled(log)
    scene['settled'] = f"{bet['on']}：用户做到了，{name}现在要兑现：{bet['forfeit']}" if won else f"{bet['on']}：这次没做满，约作废，什么都不发生，不用提"
    scene['kept'] = {'who': bet['who'], 'forfeit': bet['forfeit'], 'prop': bet['prop']} if won else None
    state['bet'] = None


def draw(body, llm, llm_json, note=lambda *_: None):
    """The steps for a message that is already on the phone: {'steps'}, empty when it cannot be shown."""
    state, beat = state_from(body), dict(body['beat'])
    missing = squad.stage(beat, state, llm, llm_json, note)
    return {'steps': [] if missing else beat.get('steps') or []}


def _among(who, scene, state, *rest):
    """A round with only some of the partners. What they do together, such as a bet, is still everybody's."""
    if not who:
        return False
    some = {**state, 'partners': {p: state['partners'][p] for p in who}}
    more = squad.step(scene, some, *rest)
    state.update({k: v for k, v in some.items() if k != 'partners'})
    return more


def step(body, llm, llm_json, pool, note=lambda *_: None):
    """One round. Returns {'danger': kind}, or {'beats', 'more', 'memory'}, or None when the models did not answer."""
    state = state_from(body)
    scene = scene_from(body, state)
    kind, lang, beats, shown = body['kind'], state['lang'], scene['beats'], len(scene['beats'])
    typed = beats[-1] if beats and beats[-1]['who'] == 'user' else None
    danger = None
    if typed:
        earlier = [b['say'] for b in state['room'][:-1] if b['who'] == 'user' and b.get('say')]
        if typed.get('form') != 'tap':
            danger = pool.submit(distress.check, typed['say'], llm_json, earlier)
        elif state['bet'] and not state['bet'].get('agreed') and typed['say'] in DEAL[lang]:
            if typed['say'] == DEAL[lang][0]:
                state['bet']['agreed'] = True
            else:
                state['bet'] = None
        else:
            squad.verdict(typed['say'], state)
    # Where this round of talking began: after the user's last word
    start = max((i + 1 for i, b in enumerate(beats) if b['who'] == 'user'), default=0)

    if kind == 'missed':
        beat = squad.coach_turn('speak', {**scene, 'note': '用户上次计划的训练没练。给一个容易的下一步。可以给的选择：' + '、'.join(MISSED_OPTIONS[lang]) + '。短的怎么短，由计划来定，你不细说'}, state, llm, note, llm_json) or {**squad.missed_beat(), 'say': MISSED[lang]}
        beat['options'] = MISSED_OPTIONS[lang]
        squad.commit(beat, scene, state)
        more = False
    elif kind == 'direct':
        more = _among([body['with']], scene, state, llm, llm_json, pool, note, start)
    elif kind == 'hello':
        # somebody new makes an entrance; who was in an earlier squad knows the user, and may leave it at that
        left = [p for p in state['partners'] if not any(b['who'] == p for b in beats)]
        beat = None
        while left and not beat:
            who = left.pop(0)
            known = state['partners'][who]['stages'] or state['partners'][who]['lines']
            beat = squad.partner_turn(who, {**scene, 'kind': 'again'} if known else {**scene, 'only_act': True}, state, llm, note)
            beat = None if beat and beat.get('quiet') else beat
        if beat:
            squad.commit(beat, scene, state)
        more = bool(beat) and bool(left)
    elif kind == 'after':
        if not beats:
            settle(scene, state, body.get('logs') or [])
        more = squad.step(scene, state, llm, llm_json, pool, note, start)
        if not more:
            if not any(b['who'] == 'coach' for b in beats) and (beats or body.get('mood') != 'quiet'):
                beat = squad.coach_turn('speak', scene, state, llm, note, llm_json)
                if beat:
                    squad.commit(beat, scene, state)
            list(pool.map(lambda p: squad.reflect(p, scene, state, llm), state['partners']))
    else:
        # after checking in everybody writes once at most, or not at all: who has written is not asked again
        done = (*(body.get('muted') or ()), *((body.get('spoke') or ()) if kind == 'arrived' else ()))
        more = _among([p for p in state['partners'] if p not in done], scene, state, llm, llm_json, pool, note, start)

    if danger:
        found = danger.result()
        if found == 'unread':
            return None
        if found:
            return {'danger': found}
    out = []
    for b in beats[shown:] + scene.get('private', []):
        if b.get('form') == 'bet':
            b['options'] = DEAL[lang]
        out.append({k: b[k] for k in ('who', 'form', 'say', 'where', 'stage', 'prop', 'steps', 'options', 'keep', 'board') if b.get(k)} | ({'bet': {'on': b['on'], 'forfeit': b['forfeit']}} if b.get('form') == 'bet' else {}))
    if typed and not out and typed.get('form') != 'tap':  # a tap has done its work even when nobody has a word to add
        return None
    return {'beats': out, 'more': bool(more), 'memory': json.loads(json.dumps(memory_of(state), ensure_ascii=False))}
