"""
Portions learned from one user's own corrections.

Most of a photo's calorie error is weight, and much of that error repeats: the model reads some foods
too heavy or too light every time, and people tend to serve themselves about the same amount. Each time
a user corrects a weight, both become known for that food. This turns those corrections into a better
first suggestion the next time the food is seen. It is arithmetic, not a model, and it only ever sees
one user's own saved meals.

For one food, on a log scale:

    seen by the model  = what was eaten + a bias for this food + noise
    what was eaten     = the user's usual portion + how much their portions vary

Both the bias and the usual portion are estimated from the corrections and pulled towards "no bias" and
"portions vary a lot" while there are few of them. The suggestion is the average of the two readings
(the photo with its bias removed, the usual portion), each weighted by how certain it is. So someone who
always has the same bowl of rice gets that bowl, and someone whose portions vary stays closer to the photo.
"""
import math

# From the 60 Nutrition5k dev dishes (evals/run_portion_sim.py --fit): how much the model's weight for a
# food is off in the same way every time, and how much it is off at random, as log standard deviations.
FOOD_BIAS_SD = 0.45
PHOTO_SD = 0.63
# Before anything is known about a user's portions of a food: they vary by about this much (an assumption).
PORTION_SD = 0.4
# How many corrections these starting values count for, against what this user's own meals show.
PRIOR_WEIGHT = 2.0

# A weight the user left alone says little: it may be right, or they may not have looked.
UNCHANGED_WEIGHT = 0.1
# One correction is enough to start: with one, the suggestion moves only part of the way, so a one-off
# (half a plate, a shared dish) does little. Waiting for two was worse on the dev errors.
MIN_CORRECTIONS = 1
# Older meals of a food are dropped, so a changed habit is picked up.
MAX_MEALS = 10
MAX_FACTOR = 3.0
# A smaller change than this is not worth showing.
MIN_CHANGE = 0.05
MAX_GRAMS = 2000


def food_key(item):
    """What a food is remembered by: its name in the nutrition table, else its own name."""
    name = item.get('match') or item.get('name')
    return name.strip().lower() if isinstance(name, str) and name.strip() else None


def _grams(value):
    if isinstance(value, bool) or not isinstance(value, (int, float)) or not 0.1 <= value <= MAX_GRAMS:
        return None
    return float(value)


def history(raw):
    """The saved meals sent by the backend, oldest first, as {food: [(read, saved, corrected)]}; bad rows are dropped."""
    foods = {}
    for row in raw if isinstance(raw, list) else []:
        if not isinstance(row, dict):
            continue
        food = row.get('food')
        read, saved = _grams(row.get('modelGrams')), _grams(row.get('grams'))
        if not isinstance(food, str) or not food.strip() or read is None or saved is None:
            continue
        foods.setdefault(food.strip().lower(), []).append((read, saved, row.get('corrected') is True))
    return {food: meals[-MAX_MEALS:] for food, meals in foods.items()}


def suggest(read, meals):
    """
    The weight to suggest for a food the model read as `read` grams, given this user's past meals of it
    [(read, saved, corrected)], or None when there is too little to go on.
    """
    if sum(1 for _, _, corrected in meals if corrected) < MIN_CORRECTIONS:
        return None
    rows = [(math.log(r), math.log(s), 1.0 if corrected else UNCHANGED_WEIGHT) for r, s, corrected in meals]
    n = sum(w for _, _, w in rows)

    # the bias for this food, pulled towards none
    precision = 1 / FOOD_BIAS_SD ** 2 + n / PHOTO_SD ** 2
    bias = sum(w * (r - s) for r, s, w in rows) / PHOTO_SD ** 2 / precision
    from_photo = math.log(read) - bias
    left = sum(w * (r - s - bias) ** 2 for r, s, w in rows)
    photo_var = (PRIOR_WEIGHT * PHOTO_SD ** 2 + left) / (PRIOR_WEIGHT + n) + 1 / precision

    # the usual portion, and how much it varies
    usual = sum(w * s for _, s, w in rows) / n
    spread = sum(w * (s - usual) ** 2 for _, s, w in rows)
    vary = (PRIOR_WEIGHT * PORTION_SD ** 2 + spread) / (PRIOR_WEIGHT + n)
    usual_var = vary * (1 + 1 / n)

    value = (from_photo / photo_var + usual / usual_var) / (1 / photo_var + 1 / usual_var)
    factor = min(MAX_FACTOR, max(1 / MAX_FACTOR, math.exp(value) / read))
    if abs(factor - 1) < MIN_CHANGE:
        return None
    grams = min(MAX_GRAMS, read * factor)
    return round(grams, 1) if grams < 10 else round(grams)


def personalise(items, past):
    """
    The items with this user's portions applied. Every item keeps the weight read from the photo as
    "modelGrams"; one that was changed also says how many corrections it rests on ("learnedFrom").
    """
    out = []
    for item in items:
        meals = past.get(food_key(item), [])
        grams = suggest(item['grams'], meals)
        out.append(dict(item, modelGrams=item['grams']) if grams is None else
                   dict(item, modelGrams=item['grams'], grams=grams, learnedFrom=sum(1 for m in meals if m[2])))
    return out
