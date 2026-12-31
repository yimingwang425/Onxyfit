import json

import pytest

import food

TABLE = {'white rice': {'kcal': 130, 'protein': 2.7, 'carb': 28, 'fat': 0.3},
         'chicken breast': {'kcal': 165, 'protein': 31, 'carb': 0, 'fat': 3.6},
         'olive oil': {'kcal': 884, 'protein': 0, 'carb': 0, 'fat': 100}}


def answer(*items, **extra):
    return json.dumps({'isFood': True, 'items': list(items), 'note': '', **extra})


def item(name, grams, match=None, per100g=None, confidence='high'):
    out = {'name': name, 'grams': grams, 'match': match, 'confidence': confidence}
    if per100g is not None:
        out['per100g'] = per100g
    return out


class FakeLlm:
    """Plays back itemised answers in order; the whole-meal question gets `whole` (a JSON answer or None)."""

    def __init__(self, *answers, whole=None):
        self.answers = list(answers)
        self.whole = whole
        self.sent = []
        self.whole_asked = 0

    def __call__(self, messages):
        if messages[0]['content'][0].get('text') == food.WHOLE_MEAL_PROMPT if isinstance(messages[0]['content'], list) else False:
            self.whole_asked += 1
            return self.whole
        self.sent.append(messages)
        return self.answers.pop(0) if self.answers else None


def test_the_table_is_loaded_and_has_common_foods():
    assert len(food.TABLE) > 500
    for name in ('white rice', 'chicken breast', 'eggs', 'olive oil', 'tofu', 'bok choy', 'dumplings'):
        assert name in food.TABLE
    assert food.TABLE['white rice']['kcal'] == pytest.approx(130, abs=5)


def test_calories_come_from_the_table_not_the_model():
    parsed, status = food.parse(answer(item('米饭', 200, 'White Rice', {'kcal': 999, 'protein': 1, 'carb': 1, 'fat': 1})), TABLE)
    assert status == 'ok'
    out = food.nutrition(parsed['items'], TABLE)
    assert out['items'][0]['kcal'] == 260 and out['items'][0]['source'] == 'table' and out['items'][0]['name'] == '米饭'
    assert out['fromTable'] == 1.0


def test_a_food_the_table_lacks_uses_the_models_values_and_says_so():
    parsed, _ = food.parse(answer(item('Rice', 100, 'white rice'), item('Mystery bar', 50, None, {'kcal': 400, 'protein': 20, 'carb': 40, 'fat': 15})), TABLE)
    out = food.nutrition(parsed['items'], TABLE)
    assert [i['source'] for i in out['items']] == ['table', 'estimate']
    assert out['totals']['kcal'] == 330
    assert out['fromTable'] == pytest.approx(130 / 330, abs=0.001)


def test_a_made_up_match_is_treated_as_no_match():
    parsed, status = food.parse(answer(item('Rice', 100, 'jasmine rice')), TABLE)
    assert parsed is None and status == 'unmatched_without_values'
    parsed, status = food.parse(answer(item('Rice', 100, 'jasmine rice', {'kcal': 130, 'protein': 3, 'carb': 28, 'fat': 0})), TABLE)
    assert parsed['items'][0]['match'] is None


@pytest.mark.parametrize('content, reason', [
    ('not json', 'invalid_json'), ('[]', 'invalid_json'), (json.dumps({'isFood': True, 'items': []}), 'no_items'),
    (answer(item('', 100, 'white rice')), 'invalid_item'), (answer(item('Rice', 0, 'white rice')), 'invalid_grams'),
    (answer(item('Rice', 5000, 'white rice')), 'invalid_grams'),
    (answer(item('Bar', 50, None, {'kcal': 2000, 'protein': 0, 'carb': 0, 'fat': 0})), 'unmatched_without_values'),
])
def test_unusable_answers_are_rejected_with_a_reason(content, reason):
    assert food.parse(content, TABLE) == (None, reason)


def test_small_amounts_keep_a_decimal_because_oil_adds_up():
    parsed, _ = food.parse(answer(item('Olive oil', 2.4, 'olive oil'), item('Rice', 150.4, 'white rice')), TABLE)
    assert [i['grams'] for i in parsed['items']] == [2.4, 150]


def test_the_range_has_the_measured_width():
    parsed, _ = food.parse(answer(item('Chicken', 100, 'chicken breast')), TABLE)
    totals = food.nutrition(parsed['items'], TABLE, calorie_range=(0.5, 2.0))['totals']
    assert (totals['kcalLow'], totals['kcal'], totals['kcalHigh']) == (82, 165, 330)


def test_no_food_is_an_answer_not_an_error():
    llm = FakeLlm(json.dumps({'isFood': False, 'items': [], 'note': 'This looks like a cat.'}))
    result, status = food.estimate(llm, image_b64='/9j/AAAA')
    assert status == 'ok' and result['isFood'] is False and result['note'] == 'This looks like a cat.'


def test_a_bad_answer_is_retried_once_then_given_up():
    good = answer(item('Rice', 100, 'white rice'))
    result, status = food.estimate(FakeLlm('oops', good), text='a bowl of rice')
    assert status == 'ok' and result['totals']['kcal'] == round(food.TABLE['white rice']['kcal'])
    assert food.estimate(FakeLlm('oops', 'oops again'), text='a bowl of rice') == (None, 'unusable')
    assert food.estimate(FakeLlm(), text='a bowl of rice') == (None, 'unavailable')


def test_the_photo_and_language_reach_the_model():
    llm = FakeLlm(answer(item('米饭', 100, 'white rice')))
    result, _ = food.estimate(llm, image_b64='iVBORw0KGgo', text=None, lang='zh')
    parts = llm.sent[0][1]['content']
    assert 'Chinese' in parts[0]['text'] and parts[1]['image_url']['url'].startswith('data:image/png;base64,iVBOR')
    assert result['lang'] == 'zh'
    llm = FakeLlm(answer(item('Rice', 100, 'white rice')))
    assert food.estimate(llm, text='中午吃了一碗米饭')[0]['lang'] == 'zh'
    assert 'Description from the user: 中午吃了一碗米饭' in llm.sent[0][1]['content'][0]['text']


def test_only_a_photo_gets_a_range_because_only_photos_were_measured():
    good = answer(item('Rice', 100, 'white rice'))
    from_photo, _ = food.estimate(FakeLlm(good), image_b64='/9j/AAAA')
    from_words, _ = food.estimate(FakeLlm(good), text='100 g rice')
    assert from_photo['totals']['kcalLow'] < from_photo['totals']['kcal'] < from_photo['totals']['kcalHigh']
    assert from_words['totals']['kcalLow'] is None and from_words['totals']['kcalHigh'] is None


def test_a_photo_is_scaled_to_the_average_of_the_item_total_and_a_whole_meal_guess():
    llm = FakeLlm(answer(item('Rice', 200, 'white rice')), whole=json.dumps({'kcal': 520, 'proteinG': 10, 'grams': 300}))
    result, _ = food.estimate(llm, image_b64='/9j/AAAA')
    rice = round(food.TABLE['white rice']['kcal'] * 2)  # 200 g
    assert result['basis'] == {'itemisedKcal': rice, 'wholeMealKcal': 520}
    assert result['totals']['kcal'] == pytest.approx((rice + 520) / 2, abs=2)
    assert result['items'][0]['grams'] == round(200 * (rice + 520) / 2 / rice)


def test_without_a_whole_meal_guess_the_items_stand():
    llm = FakeLlm(answer(item('Rice', 200, 'white rice')), whole='no idea')
    result, _ = food.estimate(llm, image_b64='/9j/AAAA')
    assert result['items'][0]['grams'] == 200 and result['basis']['wholeMealKcal'] is None


def test_scaling_is_capped_at_double_or_half():
    llm = FakeLlm(answer(item('Rice', 100, 'white rice')), whole=json.dumps({'kcal': 4000}))
    assert food.estimate(llm, image_b64='/9j/AAAA')[0]['items'][0]['grams'] == 200


def test_a_description_is_not_second_guessed():
    llm = FakeLlm(answer(item('Rice', 200, 'white rice')), whole=json.dumps({'kcal': 900}))
    result, _ = food.estimate(llm, text='200 g rice')
    assert llm.whole_asked == 0 and result['items'][0]['grams'] == 200
