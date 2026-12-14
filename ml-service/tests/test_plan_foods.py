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


def test_the_prompt_names_the_table_foods_an_allergy_rules_out():
    import app
    prompt = app.restrictions_prompt(['PEANUT'], [])
    assert 'peanut butter, smooth' in prompt and 'trail mix, regular' in prompt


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
