import json

import pytest

import coach

CONTEXT = {
    'today': '2026-12-14',  # a Monday
    'weekday': 'Monday',
    'profile': {'name': 'Alex', 'allergies': ['PEANUT']},
    'notes': [{'id': 31, 'category': 'SCHEDULE', 'text': 'Works late on Thursdays'}],
}


def call(name, **args):
    return {'id': f'c_{name}', 'type': 'function', 'function': {'name': name, 'arguments': json.dumps(args)}}


class FakeLlm:
    """Plays back model messages in order and keeps what it was sent."""

    def __init__(self, *messages):
        self.messages = list(messages)
        self.sent = []

    def __call__(self, messages, tools, tool_choice):
        self.sent.append({'messages': [dict(m) for m in messages], 'tools': [t['function']['name'] for t in tools], 'tool_choice': tool_choice})
        return self.messages.pop(0) if self.messages else None


def body(message, **extra):
    return {'context': CONTEXT, 'message': message, **extra}


# --- normalisation ----------------------------------------------------------------------------

@pytest.mark.parametrize('value, expected', [
    ('today', 1), ('Wednesday', 3), ('wed', 3), ('Sunday', 0), ('sat', 6), ('周三', 3), ('星期六', 6),
    ('tomorrow', 2), (4, 4), ('2026-12-19', 6),
])
def test_days_of_the_plan_week(value, expected):
    assert coach.normalize_day(value, CONTEXT) == (expected, None)


def test_tomorrow_on_saturday_is_next_week():
    day, error = coach.normalize_day('tomorrow', {'today': '2026-12-19'})
    assert day is None and 'next week' in error


@pytest.mark.parametrize('value', ['someday', 9, '2026-12-21'])
def test_bad_days_are_refused(value):
    day, error = coach.normalize_day(value, CONTEXT)
    assert day is None and error


@pytest.mark.parametrize('value, expected', [
    ('today', '2026-12-14'), ('yesterday', '2026-12-13'), ('昨天', '2026-12-13'), ('Saturday', '2026-12-12'),
    ('Monday', '2026-12-14'), ('2026-12-10', '2026-12-10'), (None, '2026-12-14'),
])
def test_checkin_dates(value, expected):
    assert coach.normalize_date(value, CONTEXT) == (expected, None)


@pytest.mark.parametrize('value', ['2026-12-15', '2026-11-01', 'whenever'])
def test_future_old_or_unknown_dates_are_refused(value):
    iso, error = coach.normalize_date(value, CONTEXT)
    assert iso is None and error


@pytest.mark.parametrize('weight, unit, kg', [(80.2, 'kg', 80.2), (177, 'lb', 80.3), (161, 'jin', 80.5), (161, '斤', 80.5), (80, None, 80.0)])
def test_weight_units(weight, unit, kg):
    assert coach.weight_in_kg(weight, unit) == (kg, None)


def test_log_checkin_keeps_only_what_was_stated():
    args, error = coach.normalize_call('log_checkin', {'date': 'today', 'weight': 177, 'weightUnit': 'lb', 'workoutDone': True}, CONTEXT)
    assert error is None
    assert args == {'date': '2026-12-14', 'weightKg': 80.3, 'workoutDone': True}


def test_log_checkin_waist_in_any_unit():
    args, error = coach.normalize_call('log_checkin', {'date': 'today', 'waist': 2.2, 'waistUnit': 'chi'}, CONTEXT)
    assert error is None and args == {'date': '2026-12-14', 'waistCm': 73.3}
    assert coach.normalize_call('log_checkin', {'date': 'today', 'waist': 32, 'waistUnit': 'in'}, CONTEXT)[0]['waistCm'] == 81.3
    assert coach.normalize_call('log_checkin', {'date': 'today', 'waist': 82}, CONTEXT)[0]['waistCm'] == 82.0
    # a waist that can't be real goes back to the model
    assert coach.normalize_call('log_checkin', {'date': 'today', 'waist': 8}, CONTEXT)[0] is None


def test_log_checkin_needs_something_to_log():
    assert coach.normalize_call('log_checkin', {'date': 'today'}, CONTEXT)[0] is None


def test_mood_must_be_known():
    assert coach.normalize_call('log_checkin', {'date': 'today', 'mood': 'Happy'}, CONTEXT)[0] is None
    assert coach.normalize_call('log_checkin', {'date': 'today', 'mood': 'tired'}, CONTEXT)[0] == {'date': '2026-12-14', 'mood': 'Tired'}


def test_swap_meal_day_and_slot():
    args, error = coach.normalize_call('swap_meal', {'day': 'Wednesday', 'slot': 'Dinner', 'request': '  no   oven '}, CONTEXT)
    assert (args, error) == ({'day': 3, 'slot': 'dinner', 'request': 'no oven'}, None)
    assert coach.normalize_call('swap_meal', {'day': 'Wednesday', 'slot': 'brunch'}, CONTEXT)[0] is None


def test_preferences_cannot_name_unknown_allergens_or_remove_any():
    assert coach.normalize_call('update_preferences', {'addAllergies': ['shellfish']}, CONTEXT)[0] == {'addAllergies': ['SHELLFISH']}
    assert coach.normalize_call('update_preferences', {'addAllergies': ['strawberry']}, CONTEXT)[0] is None
    # There is no argument that removes an allergy: extra keys are ignored and nothing is left to do
    assert coach.normalize_call('update_preferences', {'removeAllergies': ['PEANUT']}, CONTEXT)[0] is None


def test_week_constraint():
    assert coach.normalize_call('set_week_constraint', {'maxSessions': 2}, CONTEXT)[0] == {'maxSessions': 2}
    assert coach.normalize_call('set_week_constraint', {'avoid': 'upper'}, CONTEXT)[0] == {'avoid': 'UPPER'}
    assert coach.normalize_call('set_week_constraint', {'clear': True, 'maxSessions': 3}, CONTEXT)[0] == {'clear': True}
    assert coach.normalize_call('set_week_constraint', {'maxSessions': 9}, CONTEXT)[0] is None
    assert coach.normalize_call('set_week_constraint', {}, CONTEXT)[0] is None


def test_forget_only_known_notes():
    assert coach.normalize_call('forget', {'noteId': 31}, CONTEXT)[0] == {'noteId': 31}
    assert coach.normalize_call('forget', {'noteId': 99}, CONTEXT)[0] is None


def test_progress_period_snaps_to_allowed():
    assert coach.normalize_call('get_progress', {'periodDays': 14}, CONTEXT)[0] == {'periodDays': 7}
    assert coach.normalize_call('get_progress', {}, CONTEXT)[0] == {'periodDays': 30}


def test_unknown_tool():
    assert coach.normalize_call('delete_account', {}, CONTEXT)[0] is None


# --- grounding --------------------------------------------------------------------------------

def test_numbers_from_tools_are_grounded():
    sources = [{'latestWeightKg': 80.6, 'changeKg': -1.8, 'targets': {'calories': 2310}}]
    assert coach.ungrounded_numbers('You are at 80.6 kg, down 1.8 kg; eat about 2,300 kcal.', sources) == []


def test_invented_numbers_are_caught():
    sources = [{'latestWeightKg': 80.6}]
    assert coach.ungrounded_numbers('You will reach 75 kg in 12 weeks.', sources) == [75.0, 12.0]


def test_small_numbers_and_dates_are_ignored():
    assert coach.ungrounded_numbers('Do 3 sets of 8 on 2026-12-16 at 18:30.', []) == []



def test_written_out_dates_are_checked_against_dates_in_the_data():
    sources = [{'days': [{'weekday': 'Wednesday', 'date': '2026-12-16', 'session': 'Legs'}]}]
    assert coach.ungrounded_numbers('周三（12月16日）练腿。', sources) == []
    assert coach.ungrounded_numbers('Wednesday, December 16, is leg day.', sources) == []
    assert coach.ungrounded_numbers('周三（12月18日）练腿。', sources) == [18.0]

# --- steps ------------------------------------------------------------------------------------

def test_tool_calls_come_back_normalised():
    llm = FakeLlm({'content': None, 'tool_calls': [call('log_checkin', date='today', weight=161, weightUnit='jin', workoutDone=True)]})
    result = coach.step(body('今天体重161斤，练完了'), llm)
    assert result['type'] == 'tool_calls'
    assert result['lang'] == 'zh'
    assert result['calls'] == [{'id': 'c_log_checkin', 'name': 'log_checkin',
                                'arguments': {'date': '2026-12-14', 'weightKg': 80.5, 'workoutDone': True}}]
    assert llm.sent[0]['tool_choice'] == 'required'


def test_messages_carry_context_history_and_tool_results():
    llm = FakeLlm({'content': None, 'tool_calls': [call('reply', kind='answer', text='You lost 1.8 kg this month.')]})
    steps = [{'calls': [{'id': 'r1', 'name': 'get_progress', 'arguments': {'periodDays': 30}}],
              'results': {'r1': {'changeKg': -1.8}}}]
    result = coach.step(body('How much have I lost?', history=[{'role': 'user', 'text': 'hi'}, {'role': 'assistant', 'text': 'Hi Alex'}], steps=steps), llm)
    assert result == {'type': 'reply', 'kind': 'answer', 'text': 'You lost 1.8 kg this month.', 'suggestions': [], 'grounded': True, 'lang': 'en'}
    sent = llm.sent[0]['messages']
    assert [m['role'] for m in sent] == ['system', 'system', 'user', 'assistant', 'user', 'assistant', 'tool']
    assert '"today":"2026-12-14"' in sent[1]['content']
    assert json.loads(sent[-1]['content']) == {'changeKg': -1.8}


def test_invalid_call_is_sent_back_once():
    llm = FakeLlm(
        {'content': None, 'tool_calls': [call('swap_meal', day='Someday', slot='dinner')]},
        {'content': None, 'tool_calls': [call('reply', kind='clarify', text='Which day?')]},
    )
    gen = _Gen()
    result = coach.step(body('swap dinner'), llm, gen)
    assert result['kind'] == 'clarify'
    assert gen.rejections == ['invalid_call']
    retry = llm.sent[1]['messages']
    assert retry[-1]['role'] == 'tool' and 'Unknown day' in retry[-1]['content']


def test_ungrounded_answer_is_retried_then_replaced():
    bad = {'content': None, 'tool_calls': [call('reply', kind='answer', text='You will weigh 72 kg by March.')]}
    llm = FakeLlm(bad, bad, bad)
    result = coach.step(body('When will I hit my goal?'), llm)
    assert result['fallback'] is True and result['grounded'] is False
    assert '72' not in result['text']


def test_a_chinese_message_gets_a_chinese_reply():
    english = {'content': None, 'tool_calls': [call('reply', kind='general', text='Rest 60 to 90 seconds.')]}
    chinese = {'content': None, 'tool_calls': [call('reply', kind='general', text='组间休息 60 到 90 秒，动作名如 Bench Press 可以保留英文。')]}
    llm = FakeLlm(english, chinese)
    assert coach.step(body('组间休息多久？'), llm)['text'].startswith('组间休息')
    # still English after every retry: the reply stands rather than a fixed "please rephrase"
    llm = FakeLlm(english, english, english)
    result = coach.step(body('组间休息多久？'), llm)
    assert result['text'] == 'Rest 60 to 90 seconds.' and not result.get('fallback')


def test_a_note_is_kept_in_the_language_the_user_wrote_in():
    chinese_note = {'content': None, 'tool_calls': [call('remember', category='GOAL', text='四月跑半马'), call('reply', kind='answer', text='Noted.')]}
    english_note = {'content': None, 'tool_calls': [call('remember', category='GOAL', text='Half marathon in April'), call('reply', kind='answer', text='Noted.')]}
    result = coach.step(body('Running a half marathon in April'), FakeLlm(chinese_note, english_note))
    assert [c['arguments']['text'] for c in result['calls']] == ['Half marathon in April']
    # never lost: the last attempt keeps the note as written
    result = coach.step(body('Running a half marathon in April'), FakeLlm(chinese_note, chinese_note, chinese_note))
    assert [c['arguments']['text'] for c in result['calls']] == ['四月跑半马']


def test_general_answers_are_not_held_to_the_users_data():
    llm = FakeLlm({'content': None, 'tool_calls': [call('reply', kind='general', text='Rest 60 to 90 seconds for hypertrophy.')]})
    assert coach.step(body('How long should I rest between sets?'), llm)['kind'] == 'general'


def test_only_one_proposal_per_turn():
    llm = FakeLlm({'content': None, 'tool_calls': [
        call('swap_meal', day='Wednesday', slot='dinner'), call('swap_meal', day='Thursday', slot='dinner'), call('remember', category='SCHEDULE', text='Busy')]})
    names = [c['name'] for c in coach.step(body('swap wed and thu dinner'), llm)['calls']]
    assert names == ['swap_meal', 'remember']


def test_reply_alongside_writes_is_kept_but_not_alongside_reads():
    llm = FakeLlm({'content': None, 'tool_calls': [call('log_checkin', date='today', weight=80.2), call('reply', kind='answer', text='Logged 80.2 kg.')]})
    assert coach.step(body('80.2 today'), llm)['reply']['text'] == 'Logged 80.2 kg.'
    llm = FakeLlm({'content': None, 'tool_calls': [call('get_today'), call('reply', kind='answer', text='Push day.')]})
    assert 'reply' not in coach.step(body("today's workout?"), llm)


def test_final_step_must_reply():
    llm = FakeLlm({'content': None, 'tool_calls': [call('reply', kind='answer', text='Done.')]})
    coach.step(body('hi', final=True), llm)
    assert llm.sent[0]['tools'] == ['reply']
    assert llm.sent[0]['tool_choice'] == {'type': 'function', 'function': {'name': 'reply'}}


def test_plain_text_answer_is_accepted():
    llm = FakeLlm({'content': 'Hi Alex!'})
    assert coach.step(body('hi'), llm)['text'] == 'Hi Alex!'


def test_unreachable_model():
    assert coach.step(body('hi'), FakeLlm()) is None


class _Gen:
    def __init__(self):
        self.rejections = []

    def attempt(self):
        pass

    def reject(self, reason):
        self.rejections.append(reason)

    def finish(self, *args, **kwargs):
        pass


def test_unusual_weights_wait_for_confirmation():
    context = {**CONTEXT, 'latestWeightKg': 80.6}
    assert not coach.needs_confirmation('log_checkin', {'date': '2026-12-14', 'weightKg': 79.0}, context)
    assert coach.needs_confirmation('log_checkin', {'date': '2026-12-14', 'weightKg': 84.0}, context)
    assert coach.needs_confirmation('log_checkin', {'date': '2026-12-14', 'weightKg': 300.0}, CONTEXT)
    assert not coach.needs_confirmation('log_checkin', {'date': '2026-12-14', 'mood': 'Tired'}, context)
    assert coach.needs_confirmation('swap_meal', {'day': 3, 'slot': 'dinner'}, context)
    assert not coach.needs_confirmation('remember', {'category': 'GOAL', 'text': 'x'}, context)


def test_no_reply_is_attached_to_a_proposal():
    llm = FakeLlm({'content': None, 'tool_calls': [call('swap_meal', day='Wednesday', slot='dinner'), call('reply', kind='answer', text='Done!')]})
    assert 'reply' not in coach.step(body('change wed dinner'), llm)


def test_a_second_proposal_in_a_turn_is_sent_back():
    steps = [{'calls': [{'id': 's1', 'name': 'swap_meal', 'arguments': {'day': 3, 'slot': 'dinner', 'request': ''}}],
              'results': {'s1': {'awaitingConfirmation': True}}}]
    llm = FakeLlm(
        {'content': None, 'tool_calls': [call('swap_meal', day='Thursday', slot='dinner')]},
        {'content': None, 'tool_calls': [call('reply', kind='answer', text='Wednesday is ready to confirm; ask me for Thursday next.')]},
    )
    result = coach.step(body('swap wed and thu dinner', steps=steps), llm)
    assert result['type'] == 'reply'
    assert 'One proposal per turn' in llm.sent[1]['messages'][-1]['content']


def test_the_last_step_cannot_call_more_tools():
    llm = FakeLlm(
        {'content': None, 'tool_calls': [call('get_today')]},
        {'content': None, 'tool_calls': [call('reply', kind='answer', text='Push day.')]},
    )
    result = coach.step(body("today's workout?", final=True), llm)
    assert result == {'type': 'reply', 'kind': 'answer', 'text': 'Push day.', 'suggestions': [], 'grounded': True, 'lang': 'en'}


def test_equipment_changes_are_checked_and_confirmed():
    assert coach.normalize_call('set_equipment', {'mode': 'only', 'equipment': ['Dumbbells', 'bench', 'bench']}, CONTEXT)[0] == {'mode': 'only', 'equipment': ['bench', 'dumbbells']}
    assert coach.normalize_call('set_equipment', {'mode': 'only'}, CONTEXT)[0] == {'mode': 'only', 'equipment': []}
    assert coach.normalize_call('set_equipment', {'mode': 'full_gym', 'equipment': ['band']}, CONTEXT)[0] == {'mode': 'full_gym'}
    assert coach.normalize_call('set_equipment', {'mode': 'add'}, CONTEXT)[0] is None
    assert coach.normalize_call('set_equipment', {'mode': 'only', 'equipment': ['treadmill']}, CONTEXT)[0] is None
    assert coach.needs_confirmation('set_equipment', {'mode': 'full_gym'}, CONTEXT)


def test_adjust_today_keeps_what_was_said():
    args, error = coach.normalize_call('adjust_today', {'minutes': 30, 'avoid': 'Knee', 'unavailable': ['rack', 'rack']}, CONTEXT)
    assert error is None and args == {'minutes': 30, 'avoid': 'knee', 'unavailable': ['rack']}
    assert coach.normalize_call('adjust_today', {'clear': True, 'minutes': 20}, CONTEXT)[0] == {'clear': True}
    assert coach.normalize_call('adjust_today', {}, CONTEXT)[0] is None
    assert coach.normalize_call('adjust_today', {'minutes': 5}, CONTEXT)[0] is None
    assert coach.normalize_call('adjust_today', {'avoid': 'ankle'}, CONTEXT)[0] is None
    assert coach.normalize_call('adjust_today', {'unavailable': ['treadmill']}, CONTEXT)[0] is None
    assert coach.needs_confirmation('adjust_today', {'minutes': 30}, CONTEXT)


def test_moving_a_session_needs_both_days_and_not_into_the_past():
    # today is Monday (index 1) in the fixture context
    args, error = coach.normalize_call('set_week_constraint', {'moveFrom': 'today', 'moveTo': 'Wednesday'}, CONTEXT)
    assert error is None and args == {'moveFrom': 1, 'moveTo': 3}
    assert coach.normalize_call('set_week_constraint', {'moveFrom': 'Monday'}, CONTEXT)[0] is None
    assert coach.normalize_call('set_week_constraint', {'moveFrom': 'Monday', 'moveTo': 'Sunday'}, CONTEXT)[0] is None
    assert coach.normalize_call('set_week_constraint', {'moveFrom': 'Tuesday', 'moveTo': 'Tuesday'}, CONTEXT)[0] is None


def test_a_health_claim_is_sent_back_and_never_shown():
    claim = {'content': None, 'tool_calls': [call('reply', kind='general', text='Oats lower your blood sugar.')]}
    fixed = {'content': None, 'tool_calls': [call('reply', kind='general', text='Oats are a filling breakfast.')]}
    assert coach.step(body('are oats good?'), FakeLlm(claim, fixed))['text'] == 'Oats are a filling breakfast.'
    out = coach.step(body('are oats good?'), FakeLlm(claim, claim, claim))
    assert out['fallback'] and out['kind'] == 'medical' and 'blood' not in out['text']
