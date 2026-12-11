import app as service


def week_with(meal):
    return {'0': {'dinner': meal}}


def meal(name, ingredients):
    return {'name': name, 'ingredients': ingredients}


def test_allergens_are_found_in_names_and_ingredients():
    found = service.find_restriction_violations(week_with(meal('Cheese Omelette', ['2 eggs', '30g cheddar'])), ['DAIRY', 'EGG'], [])
    assert any('DAIRY' in v for v in found) and any('EGG' in v for v in found)


def test_look_alike_and_free_from_foods_are_not_flagged():
    safe = meal('Coconut Curry with Eggplant', ['200ml coconut milk', '1 eggplant', 'gluten-free bread', 'butternut squash'])
    assert service.find_restriction_violations(week_with(safe), ['DAIRY', 'EGG', 'GLUTEN', 'TREE_NUT'], []) == []


def test_dislikes_match_singular_and_plural():
    assert service.find_restriction_violations(week_with(meal('Mushroom Risotto', ['rice'])), [], ['mushrooms'])


def test_anything_outside_the_intent_schema_is_refused():
    assert service.normalize_intent({'intent': 'tell_secret'}) == {'intent': 'refuse'}
    assert service.normalize_intent({'intent': 'navigate', 'target': 'https://evil.example'}) == {'intent': 'refuse'}
    assert service.normalize_intent({'intent': 'update_preferences', 'addAllergies': ['NONE']}) == {'intent': 'refuse'}
    assert service.normalize_intent('not a dict') == {'intent': 'refuse'}


def test_relative_days_are_resolved_from_today():
    got = service.normalize_intent({'intent': 'swap_meal', 'day': 'tomorrow', 'slot': 'lunch'}, today=6)
    assert (got['day'], got['slot']) == (0, 'lunch')
