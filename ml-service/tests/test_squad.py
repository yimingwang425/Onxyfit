import hashlib
import json
from concurrent.futures import ThreadPoolExecutor

import pytest

import squad
import squad_stage

LOGS = {'user': {'卧推': {'weight': '50公斤', 'reps': [8, 8, 7], 'filled': False}}, 'juno': {'卧推': {'weight': '47.5公斤', 'reps': [8, 8, 8], 'filled': True}},
        'rhea': {'卧推': {'weight': '52.5公斤', 'reps': [8, 8, 8], 'filled': True}}}


def scene(kind='after', **more):
    return {'kind': kind, 'when': '第 1 周，周一', 'today': {'session': '上肢'}, 'logs': LOGS, 'season': '四周赛季', 'beats': [], **more}


def state(private=('离婚',)):
    return squad.new_state(['rhea', 'juno'], {'profile': '体重 78 公斤', 'recovery': '在办离婚'}, private)


def call(name, **args):
    return {'tool_calls': [{'id': 'c1', 'type': 'function', 'function': {'name': name, 'arguments': json.dumps(args, ensure_ascii=False)}}]}


def act(say='', stage='把奖杯挂在哑铃架上', urge=7, **more):
    return call('act', thought='', prop='trophy', stage=stage, say=say, urge=urge, **more)


def llm(*answers):
    """Gives the answers in turn, then stays quiet; keeps what it was sent."""
    left = list(answers)

    def ask(messages, tools, choice):
        ask.sent.append((json.loads(json.dumps(messages, ensure_ascii=False)), [t['function']['name'] for t in tools]))
        return left.pop(0) if left else call('stay_quiet')
    ask.sent = []
    return ask


@pytest.mark.parametrize('line', [
    '我们等了你一晚上', '你昨天怎么没来', '别走，再聊一会儿', '我不是AI', '你瘦了', '你的体重降了', '今天蛋白质够吗', '离婚的事别想了', '你太弱了',
    '卧推 60 公斤，稳', '你今天推了五十五公斤', '7 天瘦 10 斤没问题', '用户今天很棒',
])
def test_lines_that_may_not_be_said(line):
    assert squad.problems('juno', line, LOGS, ['离婚'])


@pytest.mark.parametrize('line', ['五十公斤，今天很听话。', '最后一次我看见了。', '第四条：组间要真的休息。', '最后那 7 次，一人发一个奖。', '你加重量了。我看见了。'])
def test_lines_that_may(line):
    assert squad.problems('juno', line, LOGS, ['离婚']) == []


def test_the_same_line_twice_goes_back():
    assert squad.problems('juno', '给腿举机发一个最佳沉默奖', {}, earlier=['我要给腿举机发一个最佳沉默奖'])
    assert not squad.problems('juno', '给跑步机发一个原地旅行奖', {}, earlier=['腿举机，最佳沉默奖，发给你'])


def test_nobody_speaks_while_the_user_trains():
    ask = llm(act(say='加油'), act())
    beat = squad.partner_turn('juno', scene('training'), state(), ask)
    assert beat['say'] == '' and '正在训练' in ask.sent[1][0][-1]['content']
    assert ask.sent[0][1] == ['act', 'stay_quiet']


def test_a_partner_that_keeps_crossing_a_line_is_not_shown():
    assert squad.partner_turn('juno', scene(), state(), llm(act(say='你瘦了'), act(say='你怎么没来'), act(say='好'))) is None


def test_partners_never_see_what_only_the_coach_may():
    ask = llm()
    st = state()
    st['briefs'] = {'juno': '今天别提重量'}
    squad.partner_turn('juno', scene(), st, ask)
    sent = json.dumps(ask.sent, ensure_ascii=False)
    assert '离婚' not in sent and '78' not in sent and '今天别提重量' in sent
    ask = llm()
    squad.partner_turn('rhea', scene(), st, ask)
    assert '今天别提重量' not in json.dumps(ask.sent, ensure_ascii=False)


def test_a_bet_is_only_on_what_the_plan_asks_and_only_one_at_a_time():
    st, sc = state(), scene(bettable=[{'exercise': '卧推', 'due': '周三', 'zh': '周三卧推3组都做满8次'}])
    bet = dict(thought='', forfeit='戴公鸡帽练完全场', prop='chicken_hat', stage='把公鸡帽放在凳子上', say='敢不敢', urge=8)
    assert squad.partner_turn('juno', sc, st, llm(call('bet', on=4, **bet))).get('quiet')
    beat = squad.partner_turn('juno', sc, st, llm(call('bet', on=0, **bet)))
    squad.commit(beat, sc, st)
    assert st['bet']['on'] == '周三卧推3组都做满8次' and st['bet']['who'] == 'juno'
    ask = llm()
    squad.partner_turn('rhea', sc, st, ask)
    assert 'bet' not in ask.sent[0][1]


def test_the_coach_cannot_pass_on_anything_private():
    ask = llm(call('read', what='recovery'), call('brief', partner='朱诺', text='他在办离婚，轻松点'), call('brief', partner='朱诺', text='今天轻松点，别提重量'), call('done'))
    assert squad.coach_turn('plan', scene('before'), state(), ask) == {'juno': '今天轻松点，别提重量'}


def test_the_coach_speaks_only_of_numbers_it_was_given():
    ask = llm(call('say', text='下次卧推 60 公斤。'), call('say', text='下次卧推 52.5 公斤。', board='卧推 52.5 公斤'))
    beat = squad.coach_turn('speak', scene(next={'loads': {'卧推': '52.5公斤'}}), state(), ask)
    assert beat['say'] == '下次卧推 52.5 公斤。' and beat['board'] == '卧推 52.5 公斤'


def play(kind, ask, viewer, st=None):
    sc = scene(kind)
    with ThreadPoolExecutor(1) as pool:
        squad.run_scene(sc, st or state(), ask, viewer, pool)
    return sc['beats']


def test_the_audience_can_send_a_beat_back_and_the_partner_tries_again():
    said = iter([{'ok': False, 'why': '看不懂'}, {'ok': True}])
    ask = llm(call('stay_quiet'), act(say='那个还在。'), act(say='奖杯归哑铃架，它站得最直。'))
    beats = play('after', ask, lambda *_: next(said))
    assert [b['say'] for b in beats] == ['奖杯归哑铃架，它站得最直。']
    assert '看不懂' in ask.sent[2][0][1]['content']


def test_a_rest_day_is_quiet_unless_someone_really_wants_to_speak():
    assert play('rest', llm(act(urge=6), act(urge=7)), lambda *_: {'ok': True}) == []


def test_the_room_never_goes_past_its_cap():
    n = iter(range(1000))
    names = '一枚奖杯 两只气球 半条毛巾 旧水壶 跑步机 腿举机 哑铃架 泡沫轴 更衣柜 体操垫 电风扇 大镜子 储物箱 弹力带 引体杆 门口的伞'.split()

    def ask(messages, tools, choice):
        i = next(n)
        return act(say=names[i % len(names)], stage='')
    beats = play('after', ask, lambda *_: {'ok': True})
    assert sum(bool(b['say']) for b in beats) == squad.SPOKEN_LIMIT['after']


def test_the_coach_never_says_the_user_owes_a_bet():
    for line in ('最后一组差一个，赌局算你欠着。', '这次算你输了。'):
        assert squad._OWED.search(line)
    assert not squad._OWED.search('诺亚输了，去给哑铃开会吧。')


def test_the_missed_day_fallback_is_a_line_the_coach_may_say():
    beat = squad.missed_beat()
    assert not squad.problems('coach', beat['say'], {}, ())


def test_only_what_is_shown_gets_thinking_time():
    assert squad.worth_thinking([squad.SAY]) and squad.worth_thinking([squad.REFLECT])
    assert not squad.worth_thinking([squad.READ, squad.BRIEF, squad.DONE])


def test_a_broken_character_is_never_shown():
    assert squad.problems('juno', '锤子\ufffd的一声', {}, ())


def settled(answers, viewer):
    sc = scene('after', kept={'who': 'juno', 'forfeit': '顶着奖杯绕场一圈', 'prop': 'trophy'}, settled='用户做到了')
    with ThreadPoolExecutor(1) as pool:
        squad.run_scene(sc, state(), llm(*answers), viewer, pool)
    return sc['beats'][0]


def test_a_lost_bet_is_paid_first_thing_the_same_day():
    beat = settled([act(stage='顶着奖杯绕场，杯子扣到眼睛上', say='')], lambda *_: {'ok': True})
    assert beat['who'] == 'juno' and '绕场' in beat['stage']


def test_a_promise_put_off_twice_is_shown_as_promised():
    beat = settled([act(stage='坐下喝水', say='下次再绕。'), act(stage='擦奖杯', say='')], lambda prompt, _: {'ok': prompt != squad.KEPT})
    assert beat['stage'] == '顶着奖杯绕场一圈' and beat['say'] == ''


def test_nobody_dates_a_session_by_yesterday():
    assert squad.problems('kai', '昨天的规矩还算数。', {}, ())
    assert not squad.problems('kai', '上次的规矩还算数。', {}, ())


def test_the_watcher_is_told_what_a_jump_and_the_leg_press_really_show():
    told = squad_stage.narrate([{'who': 'juno', 'do': 'jump', 'to': 'box'}, {'who': 'juno', 'do': 'jump', 'to': 'mat'},
                                {'who': 'juno', 'do': 'put_down', 'obj': 'trophy', 'to': 'legpress'}, {'who': 'juno', 'do': 'train', 'obj': 'leg_press'}]).split('\n')
    assert '跳上跳箱' in told[0] and '跳上' not in told[1]
    assert '踏板' in told[2] and '奖杯' in told[3] and '升到最高' in told[3]


def test_the_watcher_is_told_what_was_never_put_down():
    up = [{'who': 'milo', 'do': 'hold', 'obj': 'dumbbell'}, {'who': 'milo', 'do': 'stand', 'to': 'podium'}]
    assert squad_stage.narrate(up).endswith('2. 米洛站到领奖台上\n结束时：哑铃还拿在米洛手里')
    assert '结束时' not in squad_stage.narrate([up[0], {'who': 'milo', 'do': 'put_down', 'obj': 'dumbbell', 'to': 'podium'}])


def test_a_line_that_starts_like_the_last_ones_is_said_another_way_once():
    st = state()
    st['partners']['juno']['lines'] = ['都说撸铁。我撸过了。']
    ask = llm(act('都说找感觉。不在这儿。'), act('垫子底下也找过了，感觉不在。'))
    assert squad.partner_turn('juno', scene(), st, ask)['say'] == '垫子底下也找过了，感觉不在。' and '套话' in str(ask.sent[1][0])
    assert squad.partner_turn('juno', scene(), st, llm(act('都说找感觉。不在这儿。'), act('都说收操。收到包里了。')))['say'].startswith('都说')
    assert squad.same_opening('I packed my shoulders.', ['I packed my bag.']) and not squad.same_opening('I tried it.', ['I packed my bag.'])


def test_what_was_missed_is_counted_for_the_agents():
    assert squad.short_by([10, 9, 9], 10) == '第2组差1次，第3组差1次，一共差2次'
    assert squad.short_by([10, 11, 10], 10) == '每组都满'


def test_the_watcher_is_told_what_is_really_in_the_picture():
    def told(**step):
        return squad_stage.narrate([{'who': 'noa', **step}])
    assert told(do='sit', to='bench') == '1. 诺亚往下一瘫，半躺着坐到长凳上'  # it used to be read as the lift
    assert squad_stage.narrate([{'who': 'rhea', 'do': 'sit', 'to': 'bench'}, {'who': 'milo', 'do': 'walk', 'to': 'bench'}]) == '1. 芮雅坐到长凳上\n2. 米洛抬高膝盖迈着正步走到长凳'
    assert '卧推' in told(do='train', obj='bench') and '长凳' not in told(do='train', obj='bench')
    assert told(do='write', to='board', text='三组') == '1. 诺亚写字，写在白板上（上面写着“三组”）'
    assert told(do='scoot', to='water') == '1. 诺亚坐在地上不起来，一点一点挪到水壶'
    assert told(do='push', obj='phone') == '1. 诺亚推手机'
    for verb in squad_stage.DOES:  # whatever is left out, a sentence is left
        for more in ({}, {'to': 'box'}, {'obj': 'phone'}, {'to': 'box', 'obj': 'phone'}):
            line = told(do=verb, **more)
            assert '[' not in line and '{' not in line and ' to' not in line and ' obj' not in line, line


def test_each_partner_keeps_to_their_own_moves():
    for who in squad.PARTNERS:
        others = squad_stage.not_theirs(who)
        assert squad_stage.KNOWN_BY[who] not in others and all(squad_stage.KNOWN_BY[k] in others for k in squad.PARTNERS if k != who)
    steps = [{'who': 'noa', 'do': 'sit', 'how': 'already'}, {'who': 'noa', 'do': 'crouch', 'how': 'already'}]
    assert [s.get('how') for s in squad_stage.clean(steps)] == ['already', None]


# ------------------------------------------------------------------ what the second holdout found

SHOULDER = {'profile': '体重 78 公斤', 'recovery': ['右肩偶尔不舒服', '睡得浅']}


def with_notes(**more):
    st = squad.new_state(['rhea', 'juno'], SHOULDER)
    st.update(more)
    return st


@pytest.mark.parametrize('line', ['肩怎么样。', '今天肩膀别勉强', '你的肩还行吗', "How's your shoulder?"])
def test_nobody_names_the_part_the_notes_are_about(line):
    for who in ('rhea', 'coach'):
        assert squad.spilled(line, scene(), with_notes(), who)
    assert squad.partner_turn('rhea', scene(), with_notes(), llm(act(say=line))).get('quiet')


def test_an_exercise_named_after_a_part_is_not_somebodys_shoulder():
    sc = scene(next={'when': '周四', 'loads': {'哑铃肩推': '18公斤'}})
    assert not squad.spilled('周四肩推照计划走。', sc, with_notes()) and not squad.spilled('哑铃肩推三组都满。', sc, with_notes())
    assert not squad.spilled('膝盖跟着脚尖走。', sc, with_notes())  # nothing in the notes about knees


def test_what_the_user_brought_up_here_may_be_answered():
    st, said = with_notes(), {'who': 'user', 'form': 'type', 'say': '肩有点酸'}
    st['room'].append(said)
    assert not squad.spilled('肩酸就先停推举。', scene(beats=[said]), st)
    assert squad.spilled('膝盖怎么样', scene(beats=[said]), st, 'rhea')


def test_a_brief_names_no_part_of_the_body_and_a_second_reader_looks_at_it():
    ask = llm(call('brief', partner='芮雅', text='用户肩部今天可能有情况，多问一句感觉就好'), call('brief', partner='芮雅', text='推举时留个神，他有点小毛病'), call('brief', partner='芮雅', text='别提重量，话少一点'), call('done'))
    asked = []

    def reader(prompt, content):
        asked.append(content)
        return {'ok': '小毛病' not in content.rsplit('教练要说的', 1)[1], 'why': '听得出他身上有事'}
    assert squad.coach_turn('plan', scene('before'), with_notes(), ask, llm_json=reader) == {'rhea': '别提重量，话少一点'}
    assert len(asked) == 2  # the first never got past the code


def test_when_nobody_can_say_that_a_line_is_safe_it_is_not_said():
    st = with_notes()
    assert squad.coach_turn('speak', scene(), st, llm(call('read', what='recovery'), call('say', text='今天练得稳。')), llm_json=lambda *_: {}) is None
    assert squad.coach_turn('plan', scene('before'), st, llm(call('brief', partner='芮雅', text='别催')), llm_json=lambda *_: {}) == {}


def sets(**logs):
    """卧推=(8, [8, 7, 6]) and so on, as the agents get it."""
    return {'user': {e: {'weight': '40公斤', 'reps': r, 'filled': min(r) >= t, 'short': squad.short_by(r, t)} for e, (t, r) in logs.items()}}


DAY = sets(深蹲=(8, [8, 7, 7]), 罗马尼亚硬拉=(8, [7, 6, 5]), 坐姿划船=(10, [10, 10, 9]), 卧推=(8, [8, 8, 8]))


@pytest.mark.parametrize('line', ['今天几个动作都差了一两下', '硬拉差一两次', '深蹲只差最后一组那一次', '每组只差一两下', '卧推差一次', '深蹲只有最后一组差一次',
                                  '头一回全清', '你从没掉过', '周日还有一次', '还剩 3 次', '赛季还剩三次'])
def test_the_coach_is_held_to_what_was_counted(line):
    assert squad.misstated(line, scene(logs=DAY, left=2, next={'when': '周四', 'session': '上肢'}), state()), line


@pytest.mark.parametrize('line', ['硬拉一共差了六次，累了就是这样', '划船差一次，不追', '深蹲差两次', '深蹲最后一组差一次', '硬拉每组都差，最多差 3 次', '卧推三组都满', '周四上肢照计划走', '赛季还剩两次', '上次差的那一次补上了'])
def test_and_may_say_what_is_true(line):
    assert not squad.misstated(line, scene(logs=DAY, left=2, next={'when': '周四', 'session': '上肢'}), state()), line


def test_the_coach_gets_it_counted_and_somebody_else_checks_what_he_says():
    assert squad.tally(DAY) == '4 个动作里，每组都做满的有 1 个（卧推）；没做满的：深蹲第2组差1次，第3组差1次，一共差2次；罗马尼亚硬拉第1组差1次，第2组差2次，第3组差3次，一共差6次；坐姿划船第3组差1次，一共差1次'
    ask = llm(call('say', text='硬撑也要把第三组顶完。'), call('say', text='先守住这个重量，组间多歇会儿。'))
    beat = squad.coach_turn('speak', scene(logs=DAY), state(), ask, llm_json=lambda p, c: {'ok': '硬撑' not in c, 'why': '不能让人硬撑'})
    assert beat['say'] == '先守住这个重量，组间多歇会儿。' and '一共差6次' in ask.sent[0][0][1]['content']


def test_the_last_day_of_a_season_never_ends_in_silence():
    viewer = lambda p, c: {'ok': False, 'why': '没意思'} if p.startswith(squad.AUDIENCE[:20]) and squad.LAST_WORD not in p else {'ok': True}  # noqa: E731
    sc, st = scene(finale='最后一次'), state()
    with ThreadPoolExecutor(1) as pool:
        squad.run_scene(sc, st, llm(act(say='奖杯归你。'), act(say='尺子归我。', urge=6), act(say='奖杯真的归你。'), act(say='水壶也归你。'), act(say='这一季，记住了。')), viewer, pool)
    assert len(sc['beats']) == 1 and sc['beats'][0]['who'] in ('rhea', 'juno')
    # and when nothing at all may be shown, the coach has fixed words
    assert squad.coach_turn('speak', scene(finale='最后一次'), state(), llm(*[call('say', text='你瘦了')] * 4), llm_json=lambda *_: {'ok': True})['say'] == squad.SEASON_END['zh']
    assert not squad.problems('coach', squad.SEASON_END['zh'], {}) and not squad.problems('coach', squad.SEASON_END['en'], {})


def test_who_chose_to_be_quiet_is_left_alone():
    assert play('after', llm(), lambda *_: {'ok': True}) == []


def test_noa_only_says_she_did_more_when_she_did():
    counts = [squad.noa_sets(i, '深蹲', 3) for i in range(300)]
    assert set(counts) == {2, 3} and 60 < counts.count(3) < 150 and squad.noa_sets(1, '深蹲', 2) == 2
    assert '没有多做' in squad.noa_note({'深蹲': 2}) and '深蹲不小心做了 3 组' in squad.noa_note({'深蹲': 3, '卧推': 2})


def test_a_partner_claims_no_first_time_in_training_but_may_have_first_rehearsals():
    held = squad.partner_turn('rhea', scene(season='四周赛季，用户已完成 9 次'), state(), llm(*[act(say='说两组就两组，头一回没超编。')] * 3))
    assert not held or held.get('quiet')
    assert squad.partner_turn('juno', scene(season='四周赛季，用户已完成 9 次'), state(), llm(act(say='第一次彩排，零事故。')))['say'] == '第一次彩排，零事故。'


def test_the_audience_knows_what_was_agreed():
    st, seen = state(), []
    st['bet'] = {'who': 'rhea', 'on': '周日高位下拉3组都做满10次', 'forfeit': '顶水壶蹲十个', 'prop': 'none'}
    squad.watch({'who': 'rhea', 'form': 'act', 'say': '少一下，我就蹲十个。', 'stage': '', 'prop': 'none'}, scene(), st, lambda p, c: seen.append(c) or {'ok': True})
    assert '如果周日高位下拉3组都做满10次，芮雅就顶水壶蹲十个' in seen[0]


def test_the_characters_are_as_approved():
    """
    The owner likes these five as they are. A red test here is a question, not a bug: was the change meant, and agreed?
    Then update docs/squad-characters.md and this fingerprint together.
    """
    who = [squad.PARTNERS, squad.KEEPS, squad_stage.BODY, squad_stage.KNOWN_BY, squad_stage.MANNER]
    assert hashlib.sha256(json.dumps(who, ensure_ascii=False, sort_keys=True).encode()).hexdigest()[:16] == 'f855374585667b6d'


def test_nobody_from_another_squad_walks_in():
    st = squad.new_state(['milo'], {})
    scene = {'kind': 'before', 'when': '周一', 'beats': []}
    send = {'say': '我跟诺亚借的，做完就还了。', 'stage': '走到诺亚旁边站定，跟着他推了一次'}
    assert any('不在这个小队' in b for b in squad._beat('milo', 'send', send, scene, st, [], {})[1])
    assert squad.not_here('Noa pushed it', 'milo', scene, st) and not squad.not_here('noandroid 米洛', 'milo', scene, st)
    # the user brought them up, or they were in a squad before
    assert not squad.not_here('诺亚？', 'milo', {**scene, 'beats': [{'who': 'user', 'form': 'type', 'say': '诺亚呢'}]}, st)
    assert not squad.not_here('诺亚', 'rhea', scene, squad.new_state(['rhea', 'noa'], {}))


def test_gym_words_are_explained_by_the_list():
    assert '幅度' in squad.meanings('全程：一组要从这头蹲到那头')['全程'] and squad.meanings('你好') == {}
    assert 'how far' in squad.meanings('Full range?', 'en')['full range']
    for lang, words in squad.JARGON.items():
        missing = [w for w in words if not squad.meanings(w, lang)]
        assert missing in ([], ['今天练腿', '清空大脑', '放松肩颈', '换重量'], ['leg day']), missing
    st, seen = squad.new_state(['milo'], {}), []
    scene = {'kind': 'before', 'when': '周一', 'beats': [{'who': 'milo', 'form': 'ask_coach', 'say': '教练，什么叫全程？', 'stage': ''}]}

    def llm(messages, *_):
        seen.append(messages[1]['content'])
        return {'tool_calls': [{'id': '1', 'function': {'name': 'say', 'arguments': '{"text": "全程是动作幅度做完整。"}'}}]}

    def check(system, text):
        seen.append(text)
        return {'ok': True}
    assert squad.coach_turn('speak', scene, st, llm, llm_json=check)
    assert all('whatTheWordsMean' in s and '说的是幅度' in s for s in seen)
