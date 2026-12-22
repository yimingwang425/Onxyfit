import json

import pytest

import app as service
import export_foods
import food

HEADERS = {'X-Internal-Token': 'test-token'}


def replies(content):
    sent = []

    def llm(messages):
        sent.append(messages)
        return content
    llm.sent = sent
    return llm


def test_only_foods_of_the_table_that_are_not_ruled_out_come_back():
    llm = replies(json.dumps({'foods': ['Scrambled Eggs', 'Egg Whites', 'egg whites', 'toast', 'moon cheese', 7, 'tofu', 'eggs', 'fish', 'cod']}))
    found, status = food.alternatives(llm, 'aGk=', 'scrambled eggs', ['toast'])
    assert status == 'ok'
    assert found == ['egg whites', 'tofu', 'eggs', 'fish']
    text = llm.sent[0][1]['content'][0]['text']
    assert 'scrambled eggs' in text and 'toast' in text


@pytest.mark.parametrize('content, status', [(None, 'unavailable'), ('sorry', 'unusable'), ('[]', 'unusable'), ('{"foods": "eggs"}', 'unusable')])
def test_no_usable_answer(content, status):
    assert food.alternatives(replies(content), 'aGk=', 'eggs') == (None, status)


def test_the_endpoint(monkeypatch):
    client = service.app.test_client()
    monkeypatch.setattr(service, 'ML_SERVICE_TOKEN', 'test-token')
    monkeypatch.setattr(service, '_food_llm', replies('{"foods": ["egg whites"]}'))
    body = {'image': '/9j/AAAA', 'wrong': 'scrambled eggs', 'others': ['toast', None]}
    response = client.post('/api/food/alternatives', json=body, headers=HEADERS)
    assert response.status_code == 200 and response.get_json() == {'foods': ['egg whites']}
    assert client.post('/api/food/alternatives', json={'image': '/9j/AAAA'}, headers=HEADERS).status_code == 400
    assert client.post('/api/food/alternatives', json={'wrong': 'eggs'}, headers=HEADERS).status_code == 400
    assert client.post('/api/food/alternatives', json=body).status_code in (401, 403)
    monkeypatch.setattr(service, '_food_llm', replies(None))
    assert client.post('/api/food/alternatives', json=body, headers=HEADERS).status_code == 503


def test_every_food_has_a_chinese_name_of_its_own():
    names = [r[1].split('|')[0] for r in export_foods.rows()]
    assert all(names) and len(set(names)) == len(names) == len(food.TABLE)


def test_the_apps_copy_of_the_table_is_up_to_date():
    with open(export_foods.TARGET, encoding='utf-8') as f:
        assert f.read() == export_foods.content(), 'run python export_foods.py'
