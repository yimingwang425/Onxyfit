import json

import food
import portions
from test_food import FakeLlm, answer, item


def past(*meals, food='white rice'):
    return [{'food': food, 'modelGrams': read, 'grams': saved, 'corrected': corrected} for read, saved, corrected in meals]


def test_nothing_changes_without_a_correction():
    assert portions.suggest(150, []) is None
    assert portions.suggest(150, [(120, 120, False)] * 8) is None


def test_one_correction_moves_part_of_the_way_and_more_move_further():
    after_one = portions.suggest(100, [(100, 200, True)])
    after_five = portions.suggest(100, [(100, 200, True)] * 5)
    assert 100 < after_one < after_five <= 200
    assert after_five >= 170


def test_the_same_bowl_every_time_beats_an_odd_reading():
    bowl = [(90, 200, True), (130, 200, True), (110, 200, True), (100, 200, True)]
    assert 160 <= portions.suggest(60, bowl) <= 210
    assert 180 <= portions.suggest(200, bowl) <= 260


def test_when_portions_vary_the_photo_still_counts():
    varied = [(50, 100, True), (100, 200, True), (200, 400, True), (75, 150, True), (150, 300, True)]
    small, large = portions.suggest(50, varied), portions.suggest(200, varied)
    # read at half the weight every time: both go up, and a big plate still reads bigger than a small one
    assert small > 50 and large > 200 and large > 1.8 * small


def test_a_suggestion_never_leaves_a_sane_range():
    assert portions.suggest(10, [(10, 2000, True)] * 10) <= 10 * portions.MAX_FACTOR
    assert portions.suggest(1500, [(100, 300, True)] * 10) <= portions.MAX_GRAMS


def test_a_tiny_change_is_not_shown():
    assert portions.suggest(200, [(200, 206, True), (200, 204, True)]) is None


def test_history_keeps_the_latest_meals_and_drops_bad_rows():
    rows = past(*[(100, 100 + i, True) for i in range(15)]) + [
        None, {'food': ' '}, {'food': 'x', 'modelGrams': 'a', 'grams': 5}, {'food': 'x', 'modelGrams': 100, 'grams': 90000}, {'food': 'x', 'modelGrams': True, 'grams': 5}]
    kept = portions.history(rows)
    assert list(kept) == ['white rice']
    assert [saved for _, saved, _ in kept['white rice']] == [105 + i for i in range(10)]
    assert portions.history('nonsense') == {} and portions.history(None) == {}


def test_a_photo_uses_the_users_portions_and_keeps_what_was_read():
    llm = FakeLlm(answer(item('米饭', 100, 'white rice'), item('Chicken', 150, 'chicken breast')))
    mine = portions.history(past((100, 200, True), (110, 200, True), (90, 200, True)))
    draft, status = food.estimate(llm, 'aGk=', None, 'zh', past=mine)
    assert status == 'ok'
    rice, chicken = draft['items']
    assert rice['modelGrams'] == 100 and rice['grams'] > 150 and rice['learnedFrom'] == 3
    # calories follow the adjusted weight, from the table
    assert abs(rice['kcal'] - rice['grams'] * food.TABLE['white rice']['kcal'] / 100) <= 1
    assert abs(draft['totals']['kcal'] - sum(i['kcal'] for i in draft['items'])) <= 2
    assert chicken['grams'] == chicken['modelGrams'] == 150 and 'learnedFrom' not in chicken


def test_a_food_the_table_lacks_is_remembered_by_name():
    bar = item('Mystery Bar', 50, None, {'kcal': 400, 'protein': 20, 'carb': 40, 'fat': 15})
    draft, _ = food.estimate(FakeLlm(answer(bar)), 'aGk=', past=portions.history(past((50, 100, True), (50, 100, True), food='mystery bar')))
    assert draft['items'][0]['grams'] > 70


def test_what_the_user_says_is_never_adjusted():
    mine = portions.history(past((100, 200, True), (100, 200, True)))
    for image in (None, 'aGk='):
        draft, _ = food.estimate(FakeLlm(answer(item('rice', 100, 'white rice'))), image, '100 g rice', past=mine)
        assert draft['items'][0]['grams'] == 100 and 'learnedFrom' not in draft['items'][0]


def test_the_model_never_sees_earlier_meals():
    llm = FakeLlm(answer(item('rice', 100, 'white rice')))
    food.estimate(llm, 'aGk=', past=portions.history(past((100, 777, True), food='secret dumplings')))
    assert 'secret' not in json.dumps(llm.sent) and '777' not in json.dumps(llm.sent)
