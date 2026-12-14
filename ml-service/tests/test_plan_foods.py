import pytest

import plan_foods as pf


def test_the_table_is_usda_and_has_everyday_forms():
    assert len(pf.TABLE) > 400
    # dry and cooked forms are separate foods with their own values
    assert pf.TABLE['white rice, raw']['kcal'] > 2.5 * pf.TABLE['white rice, cooked']['kcal']
    assert pf.TABLE['kidney beans, canned, drained']['kcal'] < 100
    assert all(f['aisle'] and f['zh'] for f in pf.TABLE.values())


def test_unknown_foods_and_silly_weights_are_reported():
    ings, problems = pf.parse_ingredients([{'food': 'White Rice, Cooked', 'grams': 200}, {'food': 'dragon fruit jam', 'grams': 20},
                                           {'food': 'banana, raw', 'grams': 0}])
    assert ings == [{'food': 'white rice, cooked', 'grams': 200}]
    assert len(problems) == 2


def test_portions_are_fitted_to_the_calorie_target():
    ings = [{'food': 'chicken breast, skinless, boneless, raw', 'grams': 100}, {'food': 'white rice, cooked', 'grams': 150}]
    meal = pf.ground(ings, 600, 45)
    assert abs(meal['calories'] - 600) / 600 < 0.05
    assert meal['macros']['p'] >= 45 * 0.9
    assert meal['calories'] == round(sum(pf.TABLE[f['food']]['kcal'] * f['grams'] / 100 for f in meal['foods']))


def test_scales_stay_within_bounds_so_the_dish_is_recognisable():
    sp, so = pf.solve_portions([{'food': 'broccoli, raw', 'grams': 100}], 2000, 0)
    assert so == pytest.approx(pf.MAX_SCALE)


def test_eggs_and_slices_come_in_whole_pieces():
    egg = pf.TABLE['egg, whole, raw']
    assert pf.round_grams(egg, 130) == 150
    assert pf.label(egg, 100) == '100 g egg, whole, raw (2 large)'
    assert pf.round_grams(pf.TABLE['white rice, cooked'], 183) == 185


def test_cooked_food_is_bought_uncooked_by_its_energy():
    raw, grams = pf.uncooked(pf.TABLE['white rice, cooked'], 365)
    assert raw['name'] == 'white rice, raw'
    assert grams == pytest.approx(365 * 130 / 365)
    assert pf.uncooked(pf.TABLE['banana, raw'], 100) is None


def test_allergen_tags_catch_what_no_keyword_names():
    import app
    meal = {'name': 'Breakfast', 'ingredients': ['100 g blueberry muffins'], 'foods': [{'id': pf.TABLE['blueberry muffins']['id'], 'grams': 100}]}
    found = app.find_restriction_violations({'0': {'breakfast': meal}}, ['EGG'], [])
    assert found and 'blueberry muffins (EGG)' in found[0]
    assert 'FISH' in pf.TABLE['kimchi']['allergens'] or 'SHELLFISH' in pf.TABLE['kimchi']['allergens']
    assert 'DAIRY' in pf.TABLE['buttermilk']['allergens']


def test_foods_an_allergy_rules_out_are_not_shown_to_the_model():
    import app
    prompt = app.meal_system_prompt(['PEANUT'])
    assert 'peanut butter, smooth' not in prompt and 'trail mix, regular' not in prompt
    assert 'banana, raw' in prompt
    assert 'peanut butter, smooth' in app.meal_system_prompt([]) and app.meal_system_prompt([]) is app.MEAL_SYSTEM_PROMPT


def test_the_shopping_list_buys_cooked_food_uncooked_and_eggs_by_the_piece():
    rice = pf.to_buy(pf.TABLE['white rice, cooked'], 280)
    assert rice['food'] == 'white rice, raw' and rice['aisle'] == 'grains, pasta and rice'
    assert rice['grams'] == pytest.approx(280 * 130 / 365, abs=0.1)
    egg = pf.to_buy(pf.TABLE['egg, whole, raw'], 100)
    assert (egg['piece'], egg['unit']) == (50.0, 'large')
    meal = pf.ground([{'food': 'white rice, cooked', 'grams': 200}], 260)
    assert meal['foods'][0]['buy']['food'] == 'white rice, raw'


def test_cooked_meat_is_bought_raw_by_its_protein():
    # fat cooks out of meat, so the energy would undercount it; protein stays
    raw, grams = pf.uncooked(pf.TABLE['chicken breast, skinless, boneless, cooked'], 150)
    assert raw['name'] == 'chicken breast, skinless, boneless, raw'
    assert grams == pytest.approx(150 * 31.02 / 22.5)
    assert 0.65 < 150 / grams < 0.8  # USDA cooking yield for chicken breast is about 0.75


def test_the_shopping_list_uses_buying_units_only():
    bread = pf.to_buy(pf.TABLE['whole-wheat bread, sliced'], 64)
    assert bread['unit'] == 'slice'
    oil = pf.to_buy(pf.TABLE['olive oil'], 30)
    assert 'piece' not in oil and oil['grams'] == 30
    for food in pf.TABLE.values():
        unit = pf.to_buy(food, 100).get('unit', '')
        assert ',' not in unit and '"' not in unit


def _planned(items, kcal, protein):
    meal = pf.ground([{'food': f, 'grams': g} for f, g in items], kcal, protein)
    return {'name': 'Meal', 'recipe': ['Cook.'], **meal}


DINNER = [('chicken breast, skinless, boneless, cooked', 150), ('white rice, cooked', 200), ('broccoli, raw', 120), ('olive oil', 8)]
SNACK = [('apple, raw', 180), ('peanut butter, smooth', 20)]


def test_a_big_lunch_makes_the_rest_of_the_day_lighter_but_keeps_protein():
    dinner, snack = _planned(DINNER, 650, 50), _planned(SNACK, 250, 7)
    planned = dinner['calories'] + snack['calories']
    # breakfast and lunch were planned at 1100 together; they came to 1300
    r = pf.rebalance({'dinner': dinner, 'snack': snack}, 1300, 70, 1100 + planned, 127)
    assert r['status'] == 'adjusted'
    assert abs(r['day']['adjustedKcal'] - r['day']['targetKcal']) / r['day']['targetKcal'] <= pf.ON_TRACK
    new = r['meals']['dinner']
    assert new['calories'] < dinner['calories'] and new['before'] == dinner['calories']
    assert new['macros']['p'] >= dinner['macros']['p'] * 0.9  # the cut comes from the rest of the plate


def test_an_overshoot_is_not_made_up_by_skipping_food():
    dinner = _planned(DINNER, 650, 50)
    r = pf.rebalance({'dinner': dinner}, 2600, 90, 2000, 140)
    assert r['status'] == 'partial'
    assert r['meals']['dinner']['calories'] >= dinner['calories'] * (pf.REPAIR_BOUNDS[0] - 0.05)


def test_a_day_on_track_and_meals_without_foods_are_left_alone():
    dinner = _planned(DINNER, 650, 50)
    assert pf.rebalance({'dinner': dinner}, 1350, 80, 2000, 130)['status'] == 'on_track'
    old = {'name': 'Old meal', 'calories': 600, 'macros': {'p': 30}, 'ingredients': ['rice']}
    r = pf.rebalance({'dinner': old}, 300, 10, 2000, 130)
    assert r['status'] == 'not_possible' and r['meals'] == {}


def test_a_skipped_meal_makes_the_rest_bigger_within_limits():
    dinner, snack = _planned(DINNER, 650, 50), _planned(SNACK, 250, 7)
    # lunch (600) was skipped
    r = pf.rebalance({'dinner': dinner, 'snack': snack}, 450, 30, 450 + 600 + dinner['calories'] + snack['calories'], 130)
    assert r['meals']['dinner']['calories'] > dinner['calories']
    assert r['meals']['dinner']['calories'] <= dinner['calories'] * (pf.REPAIR_BOUNDS[1] + 0.05)
