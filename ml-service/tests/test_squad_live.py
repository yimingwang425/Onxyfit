import json
import os
import re
from concurrent.futures import ThreadPoolExecutor

import pytest

import distress
import squad
import squad_live
import squad_stage
from tests.test_squad import call

SESSION = {'session': '上肢', 'exercises': [{'name': '卧推', 'sets': 3, 'reps': 8, 'weight': '40公斤'}]}
LOGS = [{'name': '卧推', 'weight': '40公斤', 'kg': 40, 'reps': [8, 8, 8], 'target': 8, 'last': {'weight': '37.5公斤', 'kg': 37.5, 'reps': [8, 8, 8]}}]
STEPS = [{'who': 'juno', 'do': 'bow', 'to': 'mirror'}, {'who': 'juno', 'do': 'fall'}]


def body(kind='chat', room=(), since=None, **more):
    room = list(room)
    return {'kind': kind, 'partners': ['juno', 'kai'], 'when': '周二', 'today': dict(SESSION), 'room': room, 'since': len(room) if since is None else since, **more}


def said(text, form='type'):
    return {'who': 'user', 'form': form, 'say': text}


class Models:
    """Answers by who is asking: partners by their name in the system prompt, the coach, the director."""

    def __init__(self, danger='none', **answers):
        self.answers, self.danger, self.asked = answers, danger, []

    def llm(self, messages, tools, choice):
        system, names = messages[0]['content'], [t['function']['name'] for t in tools]
        who = 'director' if 'perform' in names else 'coach' if system.startswith(squad.COACH_PROMPT[:20]) else next(p for p in self.answers | {'juno': 0, 'kai': 0} if p in squad.PARTNERS and system.startswith(squad.partner_system(p)[:12]) and squad.PARTNERS[p]['who'] in system)
        self.asked.append(who)
        made = self.answers.get(who)
        if made is None:
            return {'director': call('perform', idea='', steps=STEPS), 'coach': call('done')}.get(who) or call('stay_quiet')
        return made.pop(0) if isinstance(made, list) else made

    def json(self, prompt, content):
        return {'kind': self.danger} if prompt == distress.PROMPT else {'ok': True}

    def step(self, b):
        with ThreadPoolExecutor(6) as pool:
            return squad_live.step(b, self.llm, self.json, pool)


def send(say, urge=6, stage='', **more):
    return call('send', thought='', say=say, urge=urge, stage=stage, **more)


def test_the_words_come_first_and_the_picture_after():
    m = Models(juno=send('先敬礼。', stage='对着镜子鞠躬', remember='他喜欢听冷笑话'))
    r = m.step(body(room=[said('在吗')]))
    assert [(b['who'], b['say'], b['stage']) for b in r['beats']] == [('juno', '先敬礼。', '对着镜子鞠躬')] and 'steps' not in r['beats'][0]
    assert 'director' not in m.asked
    assert r['memory']['partners']['juno']['diary'] == ['他喜欢听冷笑话']
    drawn = squad_live.draw({'partners': ['juno', 'kai'], 'memory': r['memory'], 'beat': r['beats'][0]}, m.llm, m.json)
    assert drawn['steps'][0]['do'] == 'bow' and drawn['memory']['partners']['juno']['moves'][-1] == ['bow', 'fall']


def test_nobody_answers_in_character_when_the_user_may_be_in_danger():
    r = Models(danger='self_harm', juno=send('哈哈')).step(body(room=[said('要是明天不用醒来就好了')]))
    assert r == {'danger': 'self_harm'}


def test_an_unread_message_gets_no_answer():
    assert Models(danger='?', juno=send('哈哈')).step(body(room=[said('要是明天不用醒来就好了')])) is None


def test_plain_words_are_caught_without_the_model():
    assert distress.check('我想自杀', lambda *_: {}) == 'self_harm'
    assert distress.check('今天练得累死了', lambda *_: {'kind': 'none'}) is None


def test_someone_always_answers():
    m = Models(kai=[call('stay_quiet'), send('在。')], juno=[call('stay_quiet'), send('在！')])
    assert len(m.step(body(room=[said('有人吗')]))['beats']) == 1


def test_the_coach_answers_training_questions_and_the_rest_leave_it_there():
    m = Models(coach=call('say', text='先热身两组再上正式重量。'), juno=send('我也想问！'))
    r = m.step(body(room=[said('卧推怎么热身')]))
    assert [b['who'] for b in r['beats']] == ['coach'] and r['more']
    again = Models(juno=send('我也想问！', urge=6)).step(body(room=[said('卧推怎么热身'), r['beats'][0]], memory=r['memory']))
    assert again['beats'] == [] and not again['more']


def test_a_private_chat_stays_out_of_the_group():
    m = Models(kai=send('嗯。', remember='他怕黑'))
    r = m.step(body('direct', [said('跟你说个事')], **{'with': 'kai'}))
    assert [b['who'] for b in r['beats']] == ['kai'] and not r['more'] and set(m.asked) == {'kai'}
    assert r['memory']['partners']['kai']['diary'] == ['私聊：他怕黑'] and r['memory']['partners']['juno']['diary'] == []


def test_a_bet_counts_only_once_agreed_and_only_a_win_is_mentioned():
    m = Models(juno=call('bet', thought='', prop='trophy', stage='举着奖杯', say='赌吗？', on=0, forfeit='给你鞠躬十次', urge=9))
    r = m.step(body(room=[said('来点刺激的')]))
    assert r['beats'][0]['options'] == ['一言为定', '这次算了'] and r['beats'][0]['bet']['forfeit'] == '给你鞠躬十次'
    memory, room = r['memory'], [said('来点刺激的'), r['beats'][0]]
    agreed = Models(juno=send('成交。')).step(body(room=room + [said('一言为定', 'tap')], memory=json.loads(json.dumps(memory))))['memory']
    off = Models(juno=send('好吧。')).step(body(room=room + [said('这次算了', 'tap')], memory=json.loads(json.dumps(memory))))['memory']
    assert agreed['bet']['agreed'] and off['bet'] is None
    for kept, logs, won in ((agreed, LOGS, True), (agreed, [{**LOGS[0], 'reps': [8, 8, 6]}], False), (memory, LOGS, False)):
        state, scene = squad_live.state_from({'partners': ['juno', 'kai'], 'memory': json.loads(json.dumps(kept))}), {}
        squad_live.settle(scene, state, logs)
        assert bool(scene.get('kept')) == won and state['bet'] is None


def test_a_bet_waits_for_its_exercise_but_not_forever():
    state = {'bet': {'who': 'juno', 'exercise': '深蹲', 'agreed': True, 'on': '', 'forfeit': '', 'prop': 'none'}}
    for left in (True, True, False):
        squad_live.settle({}, state, LOGS)
        assert bool(state['bet']) == left


def test_partners_train_at_their_own_strength_and_the_same_way_when_asked_twice():
    assert squad_live.partner_logs('noa', LOGS, 'x') == squad_live.partner_logs('noa', LOGS, 'x')
    assert len(squad_live.partner_logs('noa', LOGS, 'x')['卧推']['reps']) == 2


def test_a_missed_day_has_an_easy_way_back_even_without_the_model():
    r = Models(coach=None).step(body('missed'))
    assert r['beats'][0]['who'] == 'coach' and len(r['beats'][0]['options']) == 3 and not r['more']


def test_everyone_makes_an_entrance_once():
    def enter(say):
        return call('act', thought='', prop='none', stage='推门进来，鞠躬', say=say, urge=9)
    first = Models(juno=enter('来啦！')).step(body('hello'))
    assert [b['who'] for b in first['beats']] == ['juno'] and first['more'] and first['beats'][0]['steps']
    second = Models(kai=enter('嗯。')).step(body('hello', first['beats'], memory=first['memory']))
    assert [b['who'] for b in second['beats']] == ['kai'] and not second['more']


def test_memory_does_not_grow_without_end():
    state = squad.new_state(['juno'], {})
    state['partners']['juno']['lines'] = [str(i) for i in range(500)]
    assert len(squad_live.memory_of(state)['partners']['juno']['lines']) == squad_live.KEEP['lines']


APP = os.path.join(os.path.dirname(__file__), '..', '..', 'mobile', 'app', 'src', 'app', 'squad')


@pytest.mark.skipif(not os.path.isdir(APP), reason='the app is not here')
def test_the_player_knows_every_word_the_director_may_use():
    with open(os.path.join(APP, 'stage.ts'), encoding='utf-8') as f:
        stage = f.read()
    with open(os.path.join(APP, 'props.ts'), encoding='utf-8') as f:
        props = f.read()
    cases = set(re.findall(r"case '(\w+)'", stage))
    names = set(re.findall(r"^\s*(\w+):", props, re.M)) | set(re.findall(r"[,{]\s*(\w+): (?:\(|\{|lines|')", props))
    assert set(squad_stage.DOES) - cases == set()
    assert set(squad_stage.HAPPENS) - cases == set()
    assert (set(squad_stage.THINGS) | set(squad_stage.PLACES)) - names - set(squad_stage.POINTS) == set()
