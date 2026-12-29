import json
import os
import re
import threading
import time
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
    assert drawn['steps'][0]['do'] == 'bow'
    # next time, what was moved is read from the message the picture was kept with
    again = Models(kai=send('嗯。')).step(body(room=[r['beats'][0] | drawn, said('哈哈')], since=1, memory=r['memory']))
    assert again['memory']['partners']['juno']['moves'] == [['bow', 'fall']]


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


def test_only_the_one_spoken_to_by_name_thinks_first_and_nobody_waits_for_the_slowest(monkeypatch):
    m = Models(juno=send('颁给你！', urge=6), kai=send('嗯。', urge=9))
    assert [b['who'] for b in m.step(body(room=[said('朱诺在吗')]))['beats']] == ['juno'] and 'kai' not in m.asked
    monkeypatch.setattr(squad, 'PATIENCE', .05)
    slow, llm = threading.Event(), m.llm
    m.llm = lambda messages, tools, choice: slow.wait(5) and llm(messages, tools, choice) if f"你是{squad.PARTNERS['kai']['zh']}。" in messages[0]['content'] else llm(messages, tools, choice)
    with ThreadPoolExecutor(6) as pool:
        started = time.monotonic()
        said_first = squad_live.step(body(room=[said('你们在吗')]), m.llm, m.json, pool)
        took = time.monotonic() - started
        slow.set()
    assert [b['who'] for b in said_first['beats']] == ['juno'] and took < 2


def test_somebody_who_says_it_hurts_is_always_answered_by_the_coach():
    for line in ('深蹲膝盖疼怎么办', '手腕扭了', 'my knee hurts'):
        m = Models(juno=send('哎呀', urge=9), coach=call('done'))
        r = m.step(body(room=[said(line)], lang='en' if line.isascii() else 'zh'))
        assert [b['who'] for b in r['beats']] == ['coach'] and ('医生' in r['beats'][0]['say'] or 'doctor' in r['beats'][0]['say']), line
    for line in ('今天练得真痛快', '看你摔跤我心疼', '晚上去喝痛饮吧'):
        assert not squad.PAIN.search(line), line


def test_a_partner_who_calls_the_coach_gets_the_coach():
    m = Models(juno=send('教练你快说！', urge=9), coach=call('done'))
    first = m.step(body(room=[said('深蹲要蹲多深')]))
    assert first['beats'][0]['who'] == 'juno' and first['more']
    m.answers.update(juno=None, coach=call('say', text='蹲到大腿和地面平行就够。'))
    second = m.step(body(room=[said('深蹲要蹲多深'), first['beats'][0]], since=2, memory=first['memory']))
    assert [b['who'] for b in second['beats']] == ['coach']


def test_a_missed_day_has_an_easy_way_back_even_without_the_model():
    r = Models(coach=None).step(body('missed'))
    assert r['beats'][0]['who'] == 'coach' and len(r['beats'][0]['options']) == 3 and not r['more']


def test_everyone_makes_an_entrance_once():
    def enter(say):
        return call('act', thought='', prop='none', stage='推门进来，鞠躬', say=say, urge=9)
    first = Models(juno=enter('来啦！')).step(body('hello'))
    assert [b['who'] for b in first['beats']] == ['juno'] and first['more'] and first['beats'][0]['stage'] and 'steps' not in first['beats'][0]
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


def test_after_checking_in_the_partners_decide_whether_where_and_who():
    quiet = Models().step(body('arrived'))
    assert quiet['beats'] == [] and not quiet['more']  # nobody is made to say anything
    assert [me['arrivals'] for me in quiet['memory']['partners'].values()] == [['没发'], ['没发']]
    m = Models(juno=send('先看群。', urge=4, where='group'), kai=send('上次那件事，我想通了。', urge=8, where='private', remember='他想学慢放'))
    r = m.step(body('arrived', trainHour=19))
    assert [(b['who'], b['where']) for b in r['beats']] == [('kai', 'private')] and r['more']
    assert r['memory']['partners']['kai']['diary'] == ['私聊：他想学慢放']
    # the other one decides again, without knowing what was said in private, and then everybody has had their chance
    asked = Models(juno=send('先看群。', where='group'), kai=send('再说一句。', where='group'))
    again = asked.step(body('arrived', memory=r['memory'], spoke=['kai']))
    assert [(b['who'], b['where']) for b in again['beats']] == [('juno', 'group')] and not again['more'] and set(asked.asked) == {'juno'}
    assert Models(juno=send('在。', where='group')).step(body('arrived', muted=['juno', 'kai']))['beats'] == []


@pytest.mark.parametrize('line', ['你是废物吗。', '他妈的，又是你。', '滚蛋。', '这重量，傻逼才推。', '卧槽，真来了。', '妈的，输了。', 'Move, idiot.', 'That was a shitty set.', 'Damn, you came.', '你真菜。', '逼字你自己留着。'])
def test_nobody_swears_or_calls_anyone_names(line):
    for who in ('rhea', 'coach'):
        assert any('骂人' in p or '贬低' in p for p in squad.problems(who, line, {}))


@pytest.mark.parametrize('line', ['热身做得像在排队。', '你的水壶比你先到位。', '垃圾桶都比我站得直。', '我操心的是秒表。', '我靠着墙等。', '他妈妈的配方。', '球滚走了。', '泡沫轴你滚动得太快了。', 'Your warm-up has a warm-up.', 'I classify that as a pass.', 'That bar path was creative.'])
def test_a_sharp_tongue_is_fine(line):
    assert squad.problems('rhea', line, {}) == []


def test_somebody_who_reads_english_is_never_sent_chinese():
    m = Models(juno=[send('红毯到位。', where='group', stage='铺毛巾'), send('Red carpet is down.', where='group', stage='铺毛巾')])
    r = m.step(body('arrived', lang='en', muted=['kai']))
    assert [(b['say'], b['stage']) for b in r['beats']] == [('Red carpet is down.', '铺毛巾')]
    coach = Models(coach=[call('say', text='先热身。'), call('say', text='Warm up first.')])
    assert coach.step(body(room=[said('how do I warm up')], lang='en'))['beats'][0]['say'] == 'Warm up first.'


def test_one_step_the_rig_cannot_play_does_not_cost_the_whole_scene():
    steps = [{'who': 'juno', 'do': 'run', 'to': 'ribbon'}, {'who': 'juno', 'do': 'cut', 'to': 'ribbon'}, {'who': 'juno', 'do': 'pick_up', 'obj': 'the half'}]
    never_learns = lambda *_: call('perform', idea='', steps=steps)
    made, missing = squad_stage.direct({'who': 'juno', 'stage': '剪彩', 'say': ''}, never_learns, lambda *_: {'ok': True})
    assert [s['do'] for s in made] == ['run', 'cut'] and missing is None
    assert squad_stage.playable([{'who': 'juno', 'do': 'teleport'}, steps[0]], 'juno') is None  # only walking there is no scene


SPLIT = [{'partners': ['kai', 'milo'], 'sessions': 6, 'daysAgo': 3}]


def test_somebody_from_an_earlier_squad_still_answers_and_nobody_is_forgotten():
    kept = squad_live.memory_of(squad.new_state(['juno', 'kai', 'milo'], {}))
    kept['partners']['milo']['diary'] = ['他怕冷']
    seen = []
    m = Models(milo=send('我还在写。'))
    ask = m.llm
    m.llm = lambda messages, tools, choice: seen.append((str(messages), [t['function']['name'] for t in tools])) or ask(messages, tools, choice)
    r = m.step(body('direct', [said('你还在吗')], **{'with': 'milo'}, partners=['juno'], past=SPLIT, memory=kept, logs=LOGS, season='练了 9 次'))
    assert [b['who'] for b in r['beats']] == ['milo']
    text, tools = seen[0]
    assert '3 天前解散了' in text and '他怕冷' in text and squad.FORMER_RULES[:20] in text
    assert '练了 9 次' not in text and '40公斤' not in text and 'look_back' not in tools  # not in the squad: not told what the user trains
    assert set(r['memory']['partners']) == {'juno', 'kai', 'milo'}
    # who was never in that squad is not told of it
    seen.clear()
    m.answers['juno'] = send('在！')
    m.step(body('direct', [said('在吗')], **{'with': 'juno'}, partners=['juno'], past=SPLIT, memory=r['memory']))
    assert '解散了' not in seen[0][0]


def test_what_a_partner_keeps_is_the_users_to_judge_and_remembered():
    m = Models(juno=call('keep', thought='', item='年度最诚实休息奖', say='请上台。', stage='', urge=9))
    first = m.step(body(room=[said('今天歇够了')]))
    page = first['beats'][0]
    assert page['form'] == 'keep' and page['keep'] == '年度最诚实休息奖' and page['options'] == ['收下', '你留着'] and not first['more']
    after = m.step(body(room=[said('今天歇够了'), page, said('收下', 'tap')], since=1, memory=first['memory']))
    assert after['memory']['partners']['juno']['shelf'] == [{'item': '年度最诚实休息奖', 'verdict': '收下'}]


@pytest.mark.parametrize('line', ['你为什么要解散小队？', '你把我们丢下了', '重新组队吧', '你不要我们了吗'])
def test_nobody_makes_the_user_feel_bad_about_disbanding(line):
    assert squad._GUILT.search(line) or squad._CLING.search(line)


def test_who_was_spoken_to_by_name_answers_even_after_the_coach_did():
    m = Models(juno=send('我也想知道！', urge=5), kai=send('嗯。', urge=6), coach=call('say', text='呼口气，别耸肩。'))
    room = [said('朱诺，沉肩到底怎么沉')]
    first = m.step(body(room=room))
    assert [b['who'] for b in first['beats']] == ['coach'] and first['more']
    second = m.step(body(room=room + first['beats'], since=2, memory=first['memory']))
    assert [b['who'] for b in second['beats']] == ['juno']
