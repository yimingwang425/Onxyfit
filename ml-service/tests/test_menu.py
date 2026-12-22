"""Ordering: reading the model's answers, sizing dishes, and the search that picks."""
import json

import pytest

import app as service
import menu

AUTH = {'X-Internal-Token': 'test-token'}
RICE = {'f': 'white rice, cooked', 'g': 250, 'r': 'staple'}
CHICKEN = {'f': 'chicken breast, skinless, boneless, cooked', 'g': 150, 'r': 'protein'}
PEANUTS = {'f': 'peanuts', 'g': 15, 'r': 'other', 'per100g': {'kcal': 567, 'protein': 26, 'carb': 16, 'fat': 49}}


@pytest.fixture
def client(monkeypatch):
    monkeypatch.setattr(service, 'ML_SERVICE_TOKEN', 'test-token')
    return service.app.test_client()


def dish(name='Chicken rice', size=(600, 45), foods=(RICE, CHICKEN), type_='main', allergens=(), printed=None):
    made_of = menu.parse_breakdown(json.dumps({'dishes': [{'n': 1, 'type': type_, 'allergens': list(allergens), 'foods': list(foods)}]}), 1)[1]
    return menu.measure({'name': name, 'printedKcal': printed, 'size': size, **made_of})


def model(menu_answer, size=(600, 45), foods=(RICE, CHICKEN), fail=()):
    """A scripted model: reads the given menu, and gives every dish the same size and ingredients."""
    calls = []

    def llm(messages):
        system, asked = messages[0]['content'], messages[1]['content']
        calls.append(system)
        if system == menu.READ_PROMPT:
            return menu_answer if isinstance(menu_answer, str) or menu_answer is None else json.dumps(menu_answer)
        lines = asked.split('\n')
        if system == menu.SIZE_PROMPT:
            return json.dumps({'dishes': [[i + 1, *size] for i, l in enumerate(lines) if not any(f in l for f in fail)]})
        return json.dumps({'dishes': [{'n': i + 1, 'type': 'main', 'allergens': [], 'foods': list(foods)} for i in range(len(lines))]})
    llm.calls = calls
    return llm


# ------------------------------------------------------------------ reading

def test_a_menu_is_read_without_repeats_and_with_printed_calories():
    found, status = menu.parse_menu(json.dumps({'isMenu': True, 'dishes': [
        {'name': '宫保鸡丁 ', 'price': '32', 'kcal': None}, {'name': '宫保鸡丁'}, {'name': 'Wrap', 'kcal': 420}, {'name': ''}, 'x']}))
    assert status == 'ok'
    assert [(d['name'], d['printedKcal']) for d in found['dishes']] == [('宫保鸡丁', None), ('Wrap', 420)]
    assert menu.parse_menu('not json') == (None, 'invalid_json')
    assert menu.parse_menu('{"isMenu": false}')[0]['isMenu'] is False


def test_an_ingredient_without_numbers_gets_typical_ones_instead_of_losing_the_dish():
    d = dish(foods=[{'f': 'hand-pulled noodles', 'g': 300, 'r': 'staple'}, CHICKEN])
    assert [f['source'] for f in d['foods']] == ['estimate', 'table']
    assert d['kcal'] == pytest.approx(600, abs=3)


def test_impossible_sizes_are_not_used():
    assert menu.parse_sizes('{"dishes": [[1, 500, 30], [2, 100, 60], [3, "x", 5], [9, 400, 20], "y"]}', 3) == {1: (500, 30)}


def test_a_dish_agrees_with_its_size_in_calories_and_protein():
    d = dish(size=(700, 40))
    assert d['kcal'] == pytest.approx(700, abs=4)
    assert d['proteinG'] == pytest.approx(40, abs=1)
    assert d['kcalLow'] < 700 < d['kcalHigh']


@pytest.mark.parametrize('size, foods', [((1250, 85), [CHICKEN]), ((2400, 60), [RICE]), ((90, 4), [RICE, CHICKEN]), ((3000, 20), [RICE, CHICKEN])])
def test_the_calories_shown_are_the_order_s_even_when_the_ingredients_are_far_off(size, foods):
    assert dish(size=size, foods=foods)['kcal'] == pytest.approx(size[0], abs=4)


def test_printed_calories_win_over_the_estimate():
    d = dish(size=(700, 40), printed=500)
    assert d['kcal'] == pytest.approx(500, abs=4)
    assert (d['basis'], d['kcalLow']) == ('printed', None)


def test_a_whole_menu_goes_through_and_a_dish_that_cannot_be_sized_is_reported():
    names = [f'Dish {i}' for i in range(9)] + ['Mystery']
    llm = model({'isMenu': True, 'dishes': [{'name': n} for n in names]}, fail=('Mystery',))
    result, status = menu.read(llm, text='a menu')
    assert status == 'ok'
    assert [d['name'] for d in result['dishes']] == names[:9]
    assert result['unread'] == ['Mystery']
    assert llm.calls.count(menu.READ_PROMPT) == 1


def test_no_model_and_no_menu():
    assert menu.read(lambda _: None, text='x') == (None, 'unavailable')
    result, status = menu.read(model({'isMenu': False}), text='hello')
    assert (status, result['isMenu'], result['dishes']) == ('ok', False, [])


# ------------------------------------------------------------------ choosing

BUDGET = {'kcal': 600, 'proteinG': 40}


def test_the_dish_that_fits_comes_first_and_as_it_is():
    dishes = [dish('Big plate', (1300, 50)), dish('Right', (590, 42)), dish('Snack', (200, 5))]
    best = menu.choose(dishes, BUDGET)['picks'][0]
    assert (best['dish'], best['changes'], best['with'], best['verdict']) == (1, [], None, 'fit')


def test_half_the_rice_is_suggested_when_that_makes_it_fit():
    result = menu.choose([dish('Chicken rice', (760, 45))], BUDGET)
    best = result['picks'][0]
    assert best['changes'] == ['half_staple']
    rice = next(f for f in best['items'] if f['role'] == 'staple')
    full = next(f for f in dish('Chicken rice', (760, 45))['foods'] if f['role'] == 'staple')
    assert rice['grams'] == pytest.approx(full['grams'] / 2, abs=1)
    assert best['kcal'] == sum(f['kcal'] for f in best['items'])


def test_a_side_is_added_for_protein_never_to_fill_up():
    noodles = dish('Noodles', (480, 15), foods=[RICE])
    egg = dish('Tea egg', (80, 7), foods=[{'f': 'egg, hard-boiled', 'g': 50, 'r': 'protein'}], type_='side')
    cola = dish('Cola', (140, 0), foods=[{'f': 'cola, regular', 'g': 330, 'r': 'other'}], type_='drink')
    fries = dish('Fries', (330, 4), foods=[{'f': 'potatoes, raw', 'g': 200, 'r': 'staple'}], type_='side')
    assert menu.choose([noodles, cola, fries], BUDGET)['picks'][0]['with'] is None
    assert menu.choose([noodles, cola, fries, egg], BUDGET)['picks'][0]['with'] == 3


def test_two_of_a_small_one_and_half_of_a_huge_one():
    assert menu.choose([dish('Taco', (290, 20))], BUDGET)['picks'][0]['changes'] == ['two']
    huge = dish('Platter', (1250, 85), foods=[CHICKEN])
    assert menu.choose([huge], BUDGET)['picks'][0]['changes'] == ['half_dish']


def test_an_over_budget_menu_still_gets_an_answer_and_says_so():
    result = menu.choose([dish('Feast', (2400, 60), foods=[RICE])], BUDGET)
    assert result['picks'][0]['verdict'] == 'over'


def test_allergens_block_by_the_name_the_table_or_the_model():
    by_name = dish('宫保鸡丁', foods=[CHICKEN])
    by_food = dish('House special', foods=[CHICKEN, PEANUTS])
    by_model = dish('Satay', foods=[CHICKEN], allergens=['PEANUT'])
    fine = dish('Grilled chicken', foods=[CHICKEN])
    result = menu.choose([by_name, by_food, by_model, fine], BUDGET, ['PEANUT'], [], service.named_restrictions)
    assert [b['dish'] for b in result['blocked']] == [0, 1, 2]
    assert [p['dish'] for p in result['picks']] == [3]
    assert not result['others']


def test_a_blocked_side_is_never_added():
    noodles = dish('Noodles', (480, 15), foods=[RICE])
    egg = dish('茶叶蛋', (80, 7), foods=[{'f': 'egg, hard-boiled', 'g': 50, 'r': 'protein'}], type_='side')
    assert menu.choose([noodles, egg], BUDGET, ['EGG'], [], service.named_restrictions)['picks'][0]['with'] is None


@pytest.mark.parametrize('name, allergen, hit', [
    ('鱼香肉丝', 'FISH', False), ('清蒸鲈鱼', 'FISH', True), ('铁板鱿鱼', 'FISH', False), ('铁板鱿鱼', 'SHELLFISH', True),
    ('蚝油生菜', 'SHELLFISH', True), ('椰奶西米露', 'DAIRY', False), ('芝士焗饭', 'DAIRY', True), ('番茄炒蛋', 'EGG', True),
    ('Eggplant rice', 'EGG', False), ('Prawn noodles', 'SHELLFISH', True)])
def test_allergen_names_in_both_languages(name, allergen, hit):
    assert (service.named_restrictions([name], [allergen], [])[0] == {allergen}) is hit


def test_foods_to_avoid_in_chinese():
    assert service.named_restrictions(['香菜拌牛肉'], [], ['香菜'])[1] == ['香菜']


# ------------------------------------------------------------------ the routes

def test_the_routes_read_then_choose(client, monkeypatch):
    monkeypatch.setattr(service, '_menu_llm', model({'isMenu': True, 'dishes': [{'name': 'Chicken rice'}, {'name': 'Peanut noodles'}]}))
    read = client.post('/api/menu/read', headers=AUTH, json={'text': 'the menu'})
    assert read.status_code == 200
    dishes = read.get_json()['dishes']
    chosen = client.post('/api/menu/choose', headers=AUTH, json={'dishes': dishes, 'budget': BUDGET, 'allergies': ['PEANUT'], 'dislikes': []})
    assert chosen.status_code == 200
    body = chosen.get_json()
    assert body['picks'][0]['dish'] == 0 and body['blocked'][0] == {'dish': 1, 'allergens': ['PEANUT'], 'avoid': []}


@pytest.mark.parametrize('path, body, code', [
    ('/api/menu/read', {}, 400), ('/api/menu/read', {'image': 'no!'}, 400), ('/api/menu/read', {'image': 'A' * 3_000_001}, 413),
    ('/api/menu/choose', {'dishes': [], 'budget': BUDGET}, 400), ('/api/menu/choose', {'dishes': [{'name': 'x', 'foods': []}], 'budget': BUDGET}, 400),
    ('/api/menu/choose', {'dishes': [{'name': 'x', 'foods': [{'food': 'y', 'grams': 'NaN', 'kcal': 1, 'proteinG': 1, 'carbG': 1, 'fatG': 1}]}], 'budget': BUDGET}, 400)])
def test_bad_requests_are_refused(client, path, body, code):
    assert client.post(path, headers=AUTH, json=body).status_code == code


def test_the_routes_need_the_token_and_say_when_the_model_is_away(client, monkeypatch):
    assert client.post('/api/menu/read', json={'text': 'x'}).status_code == 401
    monkeypatch.setattr(service, '_menu_llm', lambda _: None)
    assert client.post('/api/menu/read', headers=AUTH, json={'text': 'x'}).status_code == 503


def test_an_ingredient_off_the_table_keeps_its_chinese_name():
    food = menu._food({'f': 'beef shank', 'zh': '牛腱', 'g': 100, 'r': 'protein',
                       'per100g': {'kcal': 170, 'protein': 28, 'carb': 0, 'fat': 6}}, {})
    assert (food['zh'], food['source']) == ('牛腱', 'estimate')
    assert menu._food({'f': 'beef shank', 'g': 100, 'r': 'protein'}, {})['zh'] == ''
