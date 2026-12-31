import json
import threading
import time
from types import SimpleNamespace

import pytest

import app as service
import telemetry

HEADERS = {'X-Internal-Token': 'test-token'}


@pytest.fixture
def client(monkeypatch):
    monkeypatch.setattr(service, 'ML_SERVICE_TOKEN', 'test-token')
    return service.app.test_client()


def fake_response(status=200, body=None, text=''):
    return SimpleNamespace(status_code=status, json=lambda: body, text=text or json.dumps(body or {}), headers={})


def test_routes_need_the_internal_token(client):
    assert client.post('/api/coach/step', json={}).status_code == 401
    assert client.get('/internal/metrics').status_code == 401
    assert client.get('/health').status_code == 200


def test_the_callers_trace_id_is_kept_and_returned(client, monkeypatch):
    trace = 'abcdef12-3456-7890-abcd-ef1234567890'
    response = client.get('/internal/metrics', headers={**HEADERS, 'X-Trace-Id': trace})
    assert response.headers['X-Trace-Id'] == trace


def test_a_model_call_records_tokens_and_latency(monkeypatch):
    body = {'choices': [{'message': {'content': '{"intent": "refuse"}'}, 'finish_reason': 'stop'}],
            'usage': {'prompt_tokens': 420, 'completion_tokens': 37}}
    monkeypatch.setattr(service.requests, 'post', lambda *a, **k: fake_response(200, body))
    with telemetry.generation('coach_step'):
        text = service.chat_completion([{'role': 'user', 'content': 'x'}], max_tokens=10, temperature=0, timeout=5)
    assert text == '{"intent": "refuse"}'
    calls = telemetry.metrics.snapshot()['tasks']['coach_step']['llm_calls']
    assert calls['outcomes'] == {'ok': 1}
    assert (calls['input_tokens'], calls['output_tokens']) == (420, 37)


def test_a_provider_error_is_recorded_as_such(monkeypatch):
    monkeypatch.setattr(service.requests, 'post', lambda *a, **k: fake_response(500, {}, 'boom'))
    with telemetry.generation('meal_swap'):
        assert service.chat_completion([], max_tokens=10, temperature=0, timeout=5) is None
    assert telemetry.metrics.snapshot()['tasks']['meal_swap']['llm_calls']['outcomes'] == {'http_error': 1}


def _item(name, *foods):
    return {'name': name, 'ingredients': [{'food': f, 'grams': g} for f, g in foods], 'recipe': ['x']}


def test_a_meal_plan_that_breaks_an_allergy_is_rejected_and_counted(monkeypatch):
    item = _item
    unsafe = {'breakfasts': [item('Peanut Toast', ('peanut butter, smooth', 30), ('white bread, sliced', 60))],
              'mains': [item('Rice Bowl', ('white rice, cooked', 300)), item('Potato Bake', ('potatoes, raw', 400))],
              'snacks': [item('Apple', ('apple, raw', 200))]}
    safe = {**unsafe, 'breakfasts': [item('Banana Rice Cakes', ('banana, raw', 120), ('rice cakes, brown rice, plain', 40))]}
    answers = iter([json.dumps(unsafe), json.dumps(safe)])
    monkeypatch.setattr(service, 'chat_completion', lambda *a, **k: next(answers))
    monkeypatch.setattr(service, 'find_calorie_mismatches', lambda *a: [])

    plan, status = service.generate_weekly_meal_plan({'calories': 2000, 'proteinG': 120}, 0, [False] * 7, 'BALANCED', 'SIMPLE',
                                                     allergies=['PEANUT'])
    assert status == 'ok'
    assert 'Peanut' not in json.dumps(plan)
    gens = telemetry.metrics.snapshot()['tasks']['meal_plan']['generations']
    assert gens['rejections'] == {'restrictions': 1}
    assert gens['first_attempt_success_rate'] == 0.0


def _coach_call(name, **args):
    return {'id': 'c1', 'type': 'function', 'function': {'name': name, 'arguments': json.dumps(args)}}


def test_coach_step_returns_the_next_step(client, monkeypatch):
    monkeypatch.setattr(service, 'llm_message', lambda *a, **k: {'content': None, 'tool_calls': [_coach_call('get_today')]})
    response = client.post('/api/coach/step', json={'context': {'today': '2026-12-14'}, 'message': "What's my workout today?"},
                           headers={'X-Internal-Token': 'test-token'})
    assert response.status_code == 200
    assert response.get_json() == {'type': 'tool_calls', 'calls': [{'id': 'c1', 'name': 'get_today', 'arguments': {}}], 'lang': 'en'}
    assert service.telemetry.metrics.snapshot()['tasks']['coach_step']['generations']['total'] == 1


def test_coach_step_reports_an_unreachable_model(client, monkeypatch):
    monkeypatch.setattr(service, 'llm_message', lambda *a, **k: None)
    response = client.post('/api/coach/step', json={'message': 'hi'}, headers={'X-Internal-Token': 'test-token'})
    assert response.status_code == 503


@pytest.mark.parametrize('payload', [{}, {'message': ' '}, {'message': 'hi', 'steps': 'x'}, {'message': 'hi', 'steps': [{}] * 7}])
def test_coach_step_rejects_bad_bodies(client, payload):
    response = client.post('/api/coach/step', json=payload, headers={'X-Internal-Token': 'test-token'})
    assert response.status_code == 400


def test_food_estimate_returns_a_draft(client, monkeypatch):
    monkeypatch.setattr(service, 'chat_completion', lambda *a, **k: json.dumps(
        {'isFood': True, 'note': '', 'items': [{'name': 'Rice', 'match': 'white rice', 'grams': 200, 'confidence': 'high'}]}))
    response = client.post('/api/food/estimate', json={'image': 'data:image/jpeg;base64,/9j/AAAA', 'lang': 'en'}, headers=HEADERS)
    assert response.status_code == 200
    body = response.get_json()
    assert body['isFood'] is True and body['items'][0]['source'] == 'table' and body['totals']['kcal'] > 0


@pytest.mark.parametrize('payload, status', [
    ({}, 400), ({'text': '  '}, 400), ({'image': 123}, 400), ({'image': 'not base64!'}, 400),
    ({'image': 'A' * (service.MAX_IMAGE_B64 + 4)}, 413),
])
def test_food_estimate_rejects_bad_input(client, payload, status):
    assert client.post('/api/food/estimate', json=payload, headers=HEADERS).status_code == status


def test_food_estimate_separates_an_unreachable_model_from_a_useless_answer(client, monkeypatch):
    monkeypatch.setattr(service, 'chat_completion', lambda *a, **k: None)
    assert client.post('/api/food/estimate', json={'text': 'an apple'}, headers=HEADERS).status_code == 503
    monkeypatch.setattr(service, 'chat_completion', lambda *a, **k: 'no idea')
    assert client.post('/api/food/estimate', json={'text': 'an apple'}, headers=HEADERS).status_code == 422


def test_meal_nutrition_is_computed_from_the_food_table_and_fitted_to_the_target(monkeypatch):
    library = {'breakfasts': [_item('Oats', ('rolled oats, dry', 60), ('greek yogurt, plain, nonfat', 150), ('banana, raw', 100))],
               'mains': [_item('Chicken Rice', ('chicken breast, skinless, boneless, raw', 150), ('white rice, cooked', 200)),
                         _item('Bean Bowl', ('black beans, canned, drained', 200), ('white rice, cooked', 200))],
               'snacks': [_item('Yogurt', ('greek yogurt, plain, nonfat', 200))],
               # the model's own calories are ignored
               'training_fuel': []}
    library['breakfasts'][0]['calories'] = 9999
    monkeypatch.setattr(service, 'chat_completion', lambda *a, **k: json.dumps(library))
    plan, status = service.generate_weekly_meal_plan({'calories': 2000, 'proteinG': 120}, 0, [False] * 7, 'BALANCED', 'SIMPLE')
    assert status == 'ok'
    breakfast = plan['1']['breakfast']
    target = service.item_targets({'calories': 2000, 'proteinG': 120}, 0)['breakfasts'][0]
    assert abs(breakfast['calories'] - target) / target <= 0.1
    assert sum(f['kcal'] for f in breakfast['foods']) == pytest.approx(breakfast['calories'], abs=3)
    assert breakfast['ingredients'][0].endswith('g rolled oats, dry')


def test_foods_outside_the_table_are_asked_for_again(monkeypatch):
    bad = {'breakfasts': [_item('Mystery', ('unicorn steak', 100))],
           'mains': [_item('A', ('white rice, cooked', 300)), _item('B', ('potatoes, raw', 400))],
           'snacks': [_item('Apple', ('apple, raw', 200))]}
    good = {**bad, 'breakfasts': [_item('Banana', ('banana, raw', 300))]}
    prompts = []
    answers = iter([json.dumps(bad), json.dumps(good)])

    def chat(messages, **kwargs):
        prompts.append(messages[-1]['content'])
        return next(answers)

    monkeypatch.setattr(service, 'chat_completion', chat)
    monkeypatch.setattr(service, 'find_calorie_mismatches', lambda *a: [])
    plan, status = service.generate_weekly_meal_plan({'calories': 2000, 'proteinG': 120}, 0, [False] * 7, 'BALANCED', 'SIMPLE')
    assert status == 'ok' and 'Mystery' not in json.dumps(plan)
    assert 'unicorn steak' in prompts[1]


def test_rebalance_endpoint_checks_its_numbers(client):
    r = client.post('/api/plan/rebalance', json={'meals': {}, 'eatenKcal': 'lots'}, headers={'X-Internal-Token': 'test-token'})
    assert r.status_code == 400
    r = client.post('/api/plan/rebalance', json={'meals': {}, 'eatenKcal': 900, 'eatenProteinG': 40, 'targetKcal': 2000, 'targetProteinG': 120}, headers={'X-Internal-Token': 'test-token'})
    assert r.status_code == 200 and r.get_json()['status'] == 'not_possible'


def test_a_chinese_user_gets_meal_names_and_steps_in_chinese_alongside_the_english(client, monkeypatch):
    library = {'breakfasts': [_item('Banana Oats', ('rolled oats, dry', 60), ('banana, raw', 100))],
               'mains': [_item('Chicken Rice', ('chicken breast, skinless, boneless, raw', 150), ('white rice, cooked', 200)),
                         _item('Bean Bowl', ('black beans, canned, drained', 200), ('white rice, cooked', 200))],
               'snacks': [_item('Yogurt', ('greek yogurt, plain, nonfat', 200))],
               'training_fuel': []}
    for item in [*library['breakfasts'], *library['mains'], *library['snacks']]:
        item['recipe'] = ['Mix', 'Serve']
    names_zh = {'Banana Oats': '香蕉燕麦', 'Chicken Rice': '鸡胸肉饭', 'Bean Bowl': '黑豆饭碗'}
    sent = []

    def chat(messages, **kwargs):
        prompt = messages[-1]['content']
        if prompt.startswith('Translate these meals'):
            sent.append(prompt)
            items = json.loads(prompt.split('ITEMS:\n', 1)[1])
            out = []
            for i in items:
                if i['name'] in names_zh:
                    out.append({'id': i['id'], 'name_zh': names_zh[i['name']], 'recipe_zh': ['拌匀', '装盘']})
                else:  # a wrong number of steps and an English name: neither is kept
                    out.append({'id': i['id'], 'name_zh': 'Yogurt', 'recipe_zh': ['装盘']})
            return json.dumps({'items': out})
        return json.dumps(library)

    monkeypatch.setattr(service, 'chat_completion', chat)
    monkeypatch.setattr(service, 'find_calorie_mismatches', lambda *a: [])
    body = {'restDay': {'calories': 2000, 'proteinG': 120}, 'trainingDays': [False] * 7, 'locale': 'zh-CN'}
    week = client.post('/api/meal-plan', json=body, headers=HEADERS).get_json()['weeklyMealPlan']
    assert len(sent) == 1, 'one call for the whole week'
    assert week['1']['breakfast']['name'] == 'Banana Oats'
    assert week['1']['breakfast']['name_zh'] == '香蕉燕麦'
    assert week['1']['breakfast']['recipe_zh'] == ['拌匀', '装盘']
    assert 'name_zh' not in week['1']['snack'] and 'recipe_zh' not in week['1']['snack']

    # an English user: no call, no Chinese
    sent.clear()
    week = client.post('/api/meal-plan', json={**body, 'locale': 'en'}, headers=HEADERS).get_json()['weeklyMealPlan']
    assert not sent and 'name_zh' not in json.dumps(week)


def test_a_failed_translation_leaves_the_meals_in_english(monkeypatch):
    meal = {'name': 'Bean Bowl', 'recipe': ['Mix']}
    monkeypatch.setattr(service, 'chat_completion', lambda *a, **k: None)
    assert service.add_chinese([meal], 10) == 0 and meal == {'name': 'Bean Bowl', 'recipe': ['Mix']}
    monkeypatch.setattr(service, 'chat_completion', lambda *a, **k: 'not json')
    assert service.add_chinese([meal], 10) == 0 and 'name_zh' not in meal


def test_blank_lines_from_a_queue_do_not_hold_a_call_for_ever(monkeypatch):
    class Queued(service.requests.Response):
        def close(self):
            pass

        def iter_content(self, _size):
            for _ in range(50):
                now[0] += 1
                yield b'\n'

    now = [0.0]
    monkeypatch.setattr(service.time, 'monotonic', lambda: now[0])
    with pytest.raises(service.requests.exceptions.ReadTimeout):
        service.within(10, Queued())
    assert now[0] < 13


def test_a_call_stuck_in_the_queue_is_overtaken_by_a_second_one():
    stuck, calls = threading.Event(), []

    def call():
        calls.append(1)
        if len(calls) == 1:
            stuck.wait(5)
            return 'late'
        return 'soon'

    started = time.monotonic()
    assert service.hedged(call, .05) == 'soon'
    assert time.monotonic() - started < 2
    stuck.set()
    calls.clear()
    assert service.hedged(lambda: calls.append(1) or 'at once', 5) == 'at once' and len(calls) == 1
    answers = iter([None, 'second'])
    assert service.hedged(lambda: next(answers), 5) == 'second'  # at once, not after the patience
    assert service.hedged(lambda: None, 5) is None
