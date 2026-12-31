import json

import pytest

import app as service
import review

HEADERS = {'X-Internal-Token': 'test-token'}
FRIDAY = {'code': 'missed_weekday', 'day': 5}
WEEKEND = {'code': 'weekend_over'}
FACTS = {'patterns': [WEEKEND, FRIDAY], 'userNotes': ['Prefers dumbbells', 'Works late on Fridays']}


def says(content):
    def llm(messages):
        llm.sent.append(messages)
        return content
    llm.sent = []
    return llm


@pytest.mark.parametrize('note, days', [
    ('Works late on Fridays', {5}), ('Free on Tue and Thurs', {2, 4}), ('Works Monday to Friday', set()), ('Works Mon-Fri, class on Sat', {6}),
    ('Eats out most weekends', {0, 6}), ('Prefers dumbbells', set()), ('Sundays at the in-laws', {0}), ('Got married in the sun', {0}),
    ('周五经常加班', {5}), ('每周一、三、五有课', {1, 3, 5}), ('星期三和周四晚上带孩子', {3, 4}), ('周一到周五上班', set()), ('周末回爸妈家', {0, 6}),
    ('礼拜天聚餐', {0}), ('每周三天训练', {3, 0}), ('一周练三次', set()),
])
def test_the_days_a_note_names(note, days):
    # too many is harmless ("sun", "每周三天"): the model still has to find a reason in it
    assert review.days_in(note) == days


def test_only_notes_about_the_same_day_are_asked_about():
    llm = says('{"fits": [1]}')
    assert review.link(llm, FACTS) == ({'note': 1, 'pattern': 1}, 'ok')
    pairs = json.loads(llm.sent[0][1]['content'])['pairs']
    assert pairs == [{'number': 1, 'pattern': 'often misses the workout planned on Friday', 'note': 'Works late on Fridays'}]


@pytest.mark.parametrize('facts', [
    {}, {**FACTS, 'userNotes': []}, {**FACTS, 'patterns': []}, {**FACTS, 'patterns': [WEEKEND]}, {**FACTS, 'userNotes': [3, None]},
    {**FACTS, 'patterns': [{'code': 'missed_weekday', 'day': 9}, {'code': 'protein_low'}, 'x']},
])
def test_without_a_pair_the_model_is_not_asked(facts):
    llm = says('{"fits": [1]}')
    assert review.link(llm, facts) == (None, 'nothing')
    assert llm.sent == []


@pytest.mark.parametrize('content, status', [
    ('{"fits": []}', 'nothing'), (None, 'unavailable'), ('{"fits": [2]}', 'rejected'), ('{"fits": [true]}', 'rejected'),
    ('{"fits": "1"}', 'rejected'), ('{"text": "x"}', 'rejected'), ('yes', 'rejected'),
])
def test_anything_else_links_nothing(content, status):
    assert review.link(says(content), FACTS) == (None, status)


def test_endpoint(monkeypatch):
    client = service.app.test_client()
    left = ['{"fits": [1]}', '{"fits": []}', None, 'x']
    monkeypatch.setattr(service, 'chat_completion', lambda *a, **k: left.pop(0))
    post = lambda body: client.post('/api/review/link', json=body, headers=HEADERS)
    assert post(FACTS).get_json() == {'link': {'note': 1, 'pattern': 1}}
    assert post(FACTS).get_json() == {'link': None}
    assert post(FACTS).status_code == 503
    assert post(FACTS).status_code == 422
    assert post({'patterns': 'x'}).status_code == 400
    assert client.post('/api/review/link', json=FACTS).status_code in (401, 403)
