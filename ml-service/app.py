from concurrent.futures import FIRST_COMPLETED, ThreadPoolExecutor, wait
from contextvars import copy_context
from flask import Flask, request, jsonify
import hmac
import json
import os
import re
import threading
import time
import unicodedata

import requests

import coach
import distress
import food
import menu
import plan_foods
import portions
import review
import squad
import squad_live
import telemetry

app = Flask(__name__)

# Only the backend may call this service: it must send the shared secret in X-Internal-Token.
# No CORS headers are set, so browsers can't call it directly either.
ML_SERVICE_TOKEN = os.environ.get('ML_SERVICE_TOKEN', '')


@app.before_request
def start_trace():
    # The backend sends the id of the request it is serving, so its logs and ours line up
    telemetry.trace_id_var.set(telemetry.clean_trace_id(request.headers.get('X-Trace-Id')) or telemetry.new_trace_id())


@app.after_request
def return_trace_id(response):
    response.headers['X-Trace-Id'] = telemetry.current_trace_id() or ''
    return response


@app.before_request
def require_internal_token():
    if request.path == '/health':
        return None
    if not ML_SERVICE_TOKEN:
        print("ML_SERVICE_TOKEN is not set; rejecting request")
        return jsonify({"error": "service not configured"}), 503
    supplied = request.headers.get('X-Internal-Token', '')
    if not hmac.compare_digest(supplied.encode('utf-8'), ML_SERVICE_TOKEN.encode('utf-8')):
        return jsonify({"error": "unauthorized"}), 401
    return None


# Any OpenAI-compatible chat completions API works (DeepSeek, Qwen via DashScope, OpenAI, Groq, ...):
# switching provider is a matter of setting these three variables.
LLM_BASE_URL = os.environ.get('LLM_BASE_URL', 'https://api.deepseek.com').rstrip('/')
LLM_API_KEY = os.environ.get('LLM_API_KEY') or os.environ.get('DEEPSEEK_API_KEY', '')
LLM_MODEL = os.environ.get('LLM_MODEL', 'deepseek-flash')
# For reasoning models: how much the model thinks before answering (DeepSeek: "low", "high", "max").
# These tasks are simple, so little is needed and answers come back faster. Set it to an empty
# string for a model or provider that does not accept the parameter.
LLM_REASONING_EFFORT = os.environ.get('LLM_REASONING_EFFORT', 'low').strip()
# Whether the model thinks at all, for providers that can switch it off ("enabled" or "disabled",
# sent as {"thinking": {"type": ...}} as DeepSeek expects). Empty: leave it to the provider's default.
# Off by default: on the eval sets, deepseek-flash without thinking was as accurate at classifying
# messages and made every meal plan on its first try, at a fifth of the time and cost (see
# docs/ai-quality.md). DeepSeek also ignores temperature while thinking.
LLM_THINKING = os.environ.get('LLM_THINKING', 'disabled').strip().lower()
if LLM_THINKING not in ('', 'enabled', 'disabled'):
    LLM_THINKING = ''
# Set to 0 for providers or models that reject response_format={"type": "json_object"}.
LLM_JSON_MODE = os.environ.get('LLM_JSON_MODE', '1') != '0'


RATE_LIMIT_PAUSE_SECONDS = 3

# last_call.rate_limited: whether this thread's most recent chat_completion() failed because the provider was rate limiting us.
last_call = threading.local()


_THINK_BLOCK = re.compile(r'<think>.*?</think>', re.DOTALL | re.IGNORECASE)

# Turned off for the rest of the process if the provider turns out not to accept reasoning_effort.
# With thinking switched off there is no reasoning to set the effort of.
_send_reasoning_effort = bool(LLM_REASONING_EFFORT) and LLM_THINKING != 'disabled'
# Likewise for the thinking switch.
_send_thinking = bool(LLM_THINKING)


def answer_text(message):
    """
    The model's answer and nothing else. Reasoning models return their thinking separately (in
    message["reasoning"] or message["reasoning_content"]), which is deliberately never read here;
    some providers instead put it inline in <think> tags, which are removed. Returns None when
    there is no answer, for instance when the token budget went entirely on reasoning.
    """
    content = message.get('content') if isinstance(message, dict) else None
    if not isinstance(content, str):
        return None
    content = _THINK_BLOCK.sub('', content).strip()
    return content or None


def rate_limit_wait_seconds(response):
    """How long a 429 response asks us to wait, or None if it doesn't say."""
    header = getattr(response, 'headers', None) or {}
    try:
        return float(header.get('retry-after'))
    except (TypeError, ValueError):
        pass
    match = re.search(r'try again in ([\d.]+)\s*(ms|s)\b', getattr(response, 'text', '') or '')
    if not match:
        return None
    return float(match.group(1)) / (1000 if match.group(2) == 'ms' else 1)


def within(seconds, response):
    """
    The response with its body read, or a timeout. A provider with a queue answers 200 at once and then sends
    blank lines until it is our turn, which can take minutes: the timeout of requests only counts silence.
    """
    if not isinstance(response, requests.Response):
        return response
    ends, body = time.monotonic() + seconds, []
    for chunk in response.iter_content(1):  # any more and the blank lines are collected out of sight
        body.append(chunk)
        if time.monotonic() > ends:
            response.close()
            raise requests.exceptions.ReadTimeout('no answer in time')
    response._content = b''.join(body)
    return response


def chat_completion(messages, max_tokens, temperature, timeout, json_mode=False, rate_limit_wait=0, thinking=None):
    """
    Call the configured LLM and return the reply text, or None if the call failed.
    See llm_message() for the parameters.
    """
    message = llm_message(messages, max_tokens, temperature, timeout, json_mode=json_mode, rate_limit_wait=rate_limit_wait, thinking=thinking)
    return answer_text(message) if message is not None else None


def llm_message(messages, max_tokens, temperature, timeout, json_mode=False, rate_limit_wait=0, tools=None, tool_choice=None, thinking=None):
    """
    Call the configured LLM and return its message (a dict with "content" and, when tools were
    offered, "tool_calls"), or None if the call failed or the model gave neither text nor a call.

    max_tokens has to leave room for a reasoning model's thinking as well as its answer.

    rate_limit_wait: if the provider answers 429 and asks for a wait of at most this many seconds,
    wait and try once more instead of failing. thinking: "enabled" or "disabled" for this call only,
    where the provider can switch it. Providers with a tokens-per-minute cap do this
    routinely, and the wait they name is usually short.
    """
    global _send_reasoning_effort, _send_thinking
    last_call.rate_limited = False

    payload = {
        'model': LLM_MODEL,
        'messages': messages,
        'temperature': temperature,
        'max_tokens': max_tokens,
    }
    if json_mode and LLM_JSON_MODE:
        payload['response_format'] = {'type': 'json_object'}
    if tools:
        payload['tools'] = tools
        if tool_choice:
            payload['tool_choice'] = tool_choice
    if _send_reasoning_effort and thinking != 'disabled' or thinking == 'enabled' and LLM_REASONING_EFFORT:
        payload['reasoning_effort'] = LLM_REASONING_EFFORT
    if _send_thinking:
        payload['thinking'] = {'type': thinking or LLM_THINKING}

    def post():
        return within(timeout, requests.post(
            f'{LLM_BASE_URL}/chat/completions',
            headers={'Authorization': f'Bearer {LLM_API_KEY}', 'Content-Type': 'application/json'},
            json=payload,
            timeout=timeout,  # read when called, so a retry after waiting gets the shortened one
            stream=True
        ))

    started = time.monotonic()

    def record(outcome, response=None, usage=None, finish_reason=None):
        telemetry.record_call(
            model=LLM_MODEL,
            base_url=LLM_BASE_URL,
            latency_s=time.monotonic() - started,
            outcome=outcome,
            http_status=getattr(response, 'status_code', None),
            usage=usage,
            finish_reason=finish_reason,
        )

    try:
        response = post()
        if response.status_code == 400 and 'reasoning_effort' in payload and 'reasoning_effort' in response.text:
            # This model or provider doesn't take the parameter: carry on without it
            print(f"{LLM_MODEL} rejected reasoning_effort; continuing without it")
            _send_reasoning_effort = False
            del payload['reasoning_effort']
            response = post()
        if response.status_code == 400 and 'thinking' in payload and 'thinking' in response.text:
            print(f"{LLM_MODEL} rejected the thinking switch; continuing without it")
            _send_thinking = False
            del payload['thinking']
            response = post()
        if response.status_code == 400 and payload.get('tool_choice') == 'required' and 'tool_choice' in response.text:
            # Some providers only take "auto"; the coach copes with a plain-text answer
            print(f"{LLM_MODEL} rejected tool_choice=required; continuing with auto")
            payload['tool_choice'] = 'auto'
            response = post()
        if response.status_code == 429:
            wait = rate_limit_wait_seconds(response)
            if wait is not None and wait <= rate_limit_wait:
                print(f"Rate limited; waiting {wait:.1f}s as asked")
                record('rate_limited', response)
                time.sleep(wait + 0.5)
                # what is left of this call's time, with a floor so the retry can still finish
                timeout = max(10, timeout - wait)
                started = time.monotonic()
                response = post()
    except requests.exceptions.Timeout:
        print(f"LLM call timed out ({timeout}s)")
        record('timeout')
        return None
    except requests.exceptions.RequestException as e:
        print(f"Cannot reach LLM API: {e}")
        record('unreachable')
        return None

    if response.status_code != 200:
        print(f"LLM API error: {response.status_code} {response.text[:500]}")
        if response.status_code == 429:
            record('rate_limited', response)
            # Rate limited: give the provider a moment before the caller's next attempt
            last_call.rate_limited = True
            time.sleep(RATE_LIMIT_PAUSE_SECONDS)
        else:
            record('http_error', response)
        return None
    try:
        body = response.json()
        choice = body['choices'][0]
    except (ValueError, KeyError, IndexError, TypeError) as e:
        print(f"Unexpected LLM response shape: {e}")
        record('bad_response', response)
        return None

    usage = body.get('usage') if isinstance(body, dict) else None
    finish_reason = choice.get('finish_reason') if isinstance(choice, dict) else None
    message = choice.get('message') if isinstance(choice, dict) else None
    if not isinstance(message, dict) or (answer_text(message) is None and not message.get('tool_calls')):
        print(f"LLM returned no answer text (finish_reason: {finish_reason or '?'})")
        record('no_answer', response, usage, finish_reason)
        return None
    record('ok', response, usage, finish_reason)
    return message


# Ingredient words that reveal each allergen. A plan mentioning any of them for a declared
# allergen is rejected, so the lists lean towards false alarms rather than misses.
ALLERGEN_KEYWORDS = {
    'PEANUT': ['peanut', 'groundnut', 'satay'],
    'TREE_NUT': ['almond', 'walnut', 'cashew', 'pecan', 'pistachio', 'hazelnut', 'macadamia',
                 'brazil nut', 'pine nut', 'chestnut', 'praline', 'marzipan', 'nutella', 'mixed nuts', 'nuts'],
    'DAIRY': ['milk', 'cheese', 'yogurt', 'yoghurt', 'butter', 'cream', 'whey', 'casein', 'ghee',
              'parmesan', 'mozzarella', 'feta', 'cheddar', 'ricotta', 'paneer', 'kefir', 'custard', 'buttermilk',
              'halloumi', 'mascarpone', 'gouda', 'brie', 'skyr', 'quark', 'latte'],
    'EGG': ['egg', 'mayonnaise', 'mayo', 'omelet', 'omelette', 'frittata', 'meringue', 'aioli', 'quiche'],
    'FISH': ['fish', 'salmon', 'tuna', 'cod', 'tilapia', 'trout', 'sardine', 'anchovy', 'anchovies',
             'mackerel', 'halibut', 'haddock', 'sea bass', 'snapper', 'herring', 'worcestershire',
             'flounder', 'pollock', 'surimi'],
    'SHELLFISH': ['shellfish', 'shrimp', 'prawn', 'crab', 'lobster', 'clam', 'mussel', 'oyster',
                  'scallop', 'squid', 'calamari', 'octopus', 'crayfish', 'langoustine'],
    'SOY': ['soy', 'soya', 'soybean', 'soybeans', 'tofu', 'tempeh', 'edamame', 'miso', 'tamari'],
    'GLUTEN': ['wheat', 'flour', 'bread', 'toast', 'pasta', 'spaghetti', 'noodle', 'couscous', 'barley',
               'rye', 'tortilla', 'wrap', 'cracker', 'soy sauce', 'seitan', 'bulgur', 'farro', 'semolina',
               'bagel', 'pita', 'croissant', 'pancake', 'waffle', 'granola', 'oat', 'cereal', 'breadcrumb',
               'bun', 'pizza', 'muffin', 'biscuit'],
    'SESAME': ['sesame', 'tahini', 'hummus'],
}

# The same for Chinese dish names, which menus are full of. Dishes known by a name that hides the
# allergen are listed too (kung pao is made with peanuts, most brown sauces with soy).
ALLERGEN_KEYWORDS_ZH = {
    'PEANUT': ['花生', '沙茶', '沙嗲', '宫保', '宫爆', '宮保'],
    'TREE_NUT': ['腰果', '核桃', '杏仁', '开心果', '榛子', '榛果', '松仁', '松子', '坚果', '栗子', '板栗', '夏威夷果'],
    'DAIRY': ['牛奶', '鲜奶', '奶酪', '芝士', '起司', '黄油', '奶油', '酸奶', '炼乳', '拿铁', '奶茶', '奶昔', '奶盖', '双皮奶', '牛乳'],
    'EGG': ['蛋'],
    'FISH': ['鱼', '三文', '金枪', '鳕', '鲈', '鳗', '银鳕'],
    'SHELLFISH': ['虾', '蟹', '蛤', '花甲', '蚝', '牡蛎', '扇贝', '带子', '贻贝', '青口', '鱿', '章鱼', '墨鱼', '鲍', '海鲜', '螺'],
    'SOY': ['豆腐', '豆干', '豆皮', '腐竹', '豆浆', '豆豉', '豆瓣', '黄豆', '大豆', '毛豆', '味噌', '酱油', '生抽', '老抽', '红烧', '卤'],
    'GLUTEN': ['面', '饺', '包子', '馒头', '饼', '馄饨', '抄手', '云吞', '油条', '麦', '披萨', '比萨', '汉堡', '吐司', '三明治', '寿司', '炸酱'],
    'SESAME': ['芝麻', '麻酱', '麻油', '香油'],
}
ALLERGEN_SAFE_PHRASES_ZH = {
    'DAIRY': ['椰奶', '豆奶', '杏仁奶', '燕麦奶'],
    'FISH': ['鱼香', '鱿鱼', '章鱼', '墨鱼', '鲍鱼', '鱼腥草'],
}

# Phrases that contain an allergen keyword but aren't that allergen.
ALLERGEN_SAFE_PHRASES = {
    'TREE_NUT': ['nutmeg', 'butternut', 'coconut', 'doughnut', 'donut', 'water chestnut'],
    'DAIRY': ['coconut milk', 'almond milk', 'oat milk', 'soy milk', 'rice milk', 'cashew milk',
              'peanut butter', 'almond butter', 'cashew butter', 'nut butter', 'seed butter', 'cocoa butter',
              'butternut', 'butter bean', 'butter lettuce', 'coconut cream', 'cream of tartar',
              'coconut yogurt', 'soy yogurt'],
    'EGG': ['eggplant'],
    'GLUTEN': ['buckwheat', 'rice noodle', 'rice flour', 'almond flour', 'coconut flour', 'chickpea flour',
               'corn tortilla', 'lettuce wrap', 'rice cracker'],
    'SOY': [],
}

# "dairy-free cheese", "gluten-free bread", "vegan mayo" and the like are fine for that allergen.
ALLERGEN_FREE_MARKERS = {
    'DAIRY': ['dairy-free', 'dairy free', 'vegan', 'plant-based', 'non-dairy'],
    'EGG': ['egg-free', 'egg free', 'vegan'],
    'GLUTEN': ['gluten-free', 'gluten free'],
    'TREE_NUT': ['nut-free', 'nut free'],
    'PEANUT': ['nut-free', 'nut free', 'peanut-free'],
    'SOY': ['soy-free', 'soy free'],
}

ALLERGEN_LABELS = {
    'PEANUT': 'peanuts', 'TREE_NUT': 'tree nuts', 'DAIRY': 'dairy (milk, cheese, yogurt, butter, cream, whey)',
    'EGG': 'eggs', 'FISH': 'fish', 'SHELLFISH': 'shellfish', 'SOY': 'soy',
    'GLUTEN': 'gluten (wheat, barley, rye, regular oats, bread, pasta)', 'SESAME': 'sesame',
}

MEAL_SLOTS = ['breakfast', 'lunch', 'dinner', 'snack']


def clean_allergies(values):
    if not isinstance(values, list):
        return []
    return [a for a in ALLERGEN_KEYWORDS if a in values]


def _plain_text(value, extra=''):
    """Keep letters of any language (and the given extra characters); everything else becomes a space."""
    return re.sub(r'\s+', ' ', ''.join(ch if ch.isalpha() or ch in extra else ' ' for ch in value)).strip()


def clean_dislikes(values):
    """Foods to avoid end up in the prompt: keep at most 10 short entries of letters only, in any language."""
    if not isinstance(values, list):
        return []
    cleaned = []
    for value in values:
        if not isinstance(value, str):
            continue
        text = _plain_text(value, ' -').lower()[:30].strip()
        if text and text not in cleaned:
            cleaned.append(text)
    return cleaned[:10]


def _contains_term(text, term):
    """Whole-word match that treats singular and plural alike ("mushrooms" finds "mushroom")."""
    if not term.isascii():
        # Languages written without spaces, like Chinese, have no word boundaries to match on
        return term in text
    if term.endswith('ies') and len(term) > 4:
        pattern = re.escape(term[:-3]) + r'(?:y|ies)'
    else:
        if term.endswith('oes') and len(term) > 4:
            term = term[:-2]
        elif term.endswith('s') and not term.endswith('ss') and len(term) > 3:
            term = term[:-1]
        pattern = re.escape(term) + r'(?:e?s)?'
    return re.search(r'\b' + pattern + r'\b', text) is not None


_DASHES = dict.fromkeys(map(ord, '\u2010\u2011\u2012\u2013\u2014\u2015\u2212'), '-')


def _normalize_food_text(text):
    """Lower case, with typographic hyphens, quotes and spaces turned into plain ones ("Gluten\u2011Free" -> "gluten-free")."""
    text = unicodedata.normalize('NFKC', str(text)).translate(_DASHES)
    return text.replace('\u2019', "'").replace('\u2018', "'").lower()


def _meal_texts(meal):
    """Every piece of text in a meal that names food: the dish name and each ingredient."""
    texts = [str(meal.get('name', ''))]
    ingredients = meal.get('ingredients', [])
    if isinstance(ingredients, list):
        for ingredient in ingredients:
            if isinstance(ingredient, dict):
                texts.append(' '.join(str(v) for v in ingredient.values()))
            else:
                texts.append(str(ingredient))
    return [_normalize_food_text(t) for t in texts if t]


def _without_free_from(text):
    """Drop "X-free" and "X free" claims ("oat-free bar", "nut free"), which name a food to say it is absent."""
    return re.sub(r"[a-z']+(?:-| )free\b", ' ', text)


def find_restriction_violations(weekly_plan, allergies, dislikes):
    """List the meals that mention a declared allergen or a food the user asked to avoid."""
    violations = []
    if not isinstance(weekly_plan, dict):
        return violations

    for day, meals in weekly_plan.items():
        if not isinstance(meals, dict):
            continue
        for slot in MEAL_SLOTS:
            meal = meals.get(slot)
            if not isinstance(meal, dict):
                continue
            texts = _meal_texts(meal)
            name_text = _normalize_food_text(str(meal.get('name', '')))
            for text in texts:
                # say so when only the name is the problem: told just "contains cheese", the model
                # kept the ingredients and the name ("Cottage Cheese Alternative")
                where = 'its name mentions' if text == name_text else 'contains'
                for allergen in allergies:
                    if any(marker in text for marker in ALLERGEN_FREE_MARKERS.get(allergen, [])):
                        continue
                    checked = _without_free_from(text)
                    for phrase in ALLERGEN_SAFE_PHRASES.get(allergen, []):
                        checked = checked.replace(phrase, ' ')
                    hit = next((k for k in ALLERGEN_KEYWORDS[allergen] if _contains_term(checked, k)), None)
                    if hit:
                        violations.append(f'Day {day} {slot} "{meal.get("name", "?")}" {where} {hit} ({allergen})')
                for dislike in dislikes:
                    if _contains_term(text, dislike):
                        violations.append(f'Day {day} {slot} "{meal.get("name", "?")}" {where} {dislike} (avoid)')
            # foods from the table carry their own allergen tags, which catch what no keyword names
            # (muffins hold egg and milk, kimchi often fish sauce)
            for item in meal.get('foods') or []:
                food = plan_foods.BY_ID.get(item.get('id')) if isinstance(item, dict) else None
                for allergen in allergies:
                    if food and allergen in food['allergens']:
                        violations.append(f'Day {day} {slot} "{meal.get("name", "?")}" contains {food["name"]} ({allergen})')
    return list(dict.fromkeys(violations))


def named_restrictions(texts, allergies, dislikes):
    """The user's allergens and disliked foods that these names mention, in English or Chinese: (set, list)."""
    allergens, avoided = set(), []
    for text in map(_normalize_food_text, texts):
        for allergen in allergies:
            checked = text
            if not any(marker in text for marker in ALLERGEN_FREE_MARKERS.get(allergen, [])):
                checked = _without_free_from(checked)
                for phrase in ALLERGEN_SAFE_PHRASES.get(allergen, []) + ALLERGEN_SAFE_PHRASES_ZH.get(allergen, []):
                    checked = checked.replace(phrase, ' ')
                if any(_contains_term(checked, k) for k in ALLERGEN_KEYWORDS[allergen] + ALLERGEN_KEYWORDS_ZH[allergen]):
                    allergens.add(allergen)
        avoided += [d for d in dislikes if d not in avoided and _contains_term(text, d)]
    return allergens, avoided


def restrictions_prompt(allergies, dislikes):
    lines = []
    if allergies:
        names = '; '.join(ALLERGEN_LABELS[a] for a in allergies)
        # The same words the checker looks for, so the model knows what will get a meal rejected
        forbidden = sorted({word for a in allergies for word in ALLERGEN_KEYWORDS[a]})
        lines.append(
            f"FOOD ALLERGIES (medical, absolute): the user is allergic to: {names}. "
            "No meal may contain these or anything made from them, in any amount, including sauces, "
            "toppings and garnishes. Do not suggest them as optional. "
            f"That rules out every one of these, in names and in ingredients: {', '.join(forbidden)}. "
            "Build meals from foods that are naturally free of the allergens instead. "
            "Name each meal after what is in it, never after an allergen food, not even as an 'alternative' or 'free' version."
        )
    if dislikes:
        lines.append(f"FOODS TO AVOID: do not use any of these: {', '.join(dislikes)}.")
    return '\n'.join(lines)


# How much cooking the user is willing to do. The plan has to be something they will really make.
COOKING_EFFORTS = {
    'MINIMAL': {
        'max_ingredients': 5,
        'mains': 3,
        'breakfasts': 2,
        'rules': (
            "The user barely cooks. Every item must need no real cooking: assemble, boil, toast or microwave only. "
            "At most 5 ingredients and 10 minutes per item, at most 2 steps. "
            "Think 'microwave rice with canned beans and frozen vegetables' or 'a banana and a handful of raisins', "
            "never 'vegetables sauteed in olive oil with fresh herbs'."
        ),
    },
    'SIMPLE': {
        'max_ingredients': 7,
        'mains': 4,
        'breakfasts': 2,
        'rules': (
            "The user wants quick, simple food. At most 7 ingredients and 20 minutes per item, one pan or one pot, "
            "at most 4 short steps. Breakfasts and snacks should need little or no cooking."
        ),
    },
    'ENTHUSIAST': {
        'max_ingredients': 10,
        'mains': 5,
        'breakfasts': 3,
        'rules': "The user enjoys cooking. At most 10 ingredients and 40 minutes per item, at most 6 steps.",
    },
}

# Share of a rest day's calories and protein given to each meal.
MEAL_SHARES = {'breakfast': 0.25, 'lunch': 0.30, 'dinner': 0.30, 'snack': 0.15}

DIET_RULES = {
    'VEGETARIAN': "The user is vegetarian: no meat, poultry, fish or seafood in anything.",
    'HIGH_PROTEIN': "The user prefers high-protein food: build every item around a clear protein source.",
}


def item_targets(rest_day, fuel_kcal):
    """Calorie and protein target of one item in each group of the meal library."""
    calories = rest_day['calories']
    protein = rest_day['proteinG']
    targets = {
        'breakfasts': (calories * MEAL_SHARES['breakfast'], protein * MEAL_SHARES['breakfast']),
        'mains': (calories * MEAL_SHARES['dinner'], protein * MEAL_SHARES['dinner']),
        'snacks': (calories * MEAL_SHARES['snack'], protein * MEAL_SHARES['snack']),
        'training_fuel': (fuel_kcal, 0),
    }
    return {group: (round(kcal / 10) * 10, round(p)) for group, (kcal, p) in targets.items()}


def find_effort_mismatches(library, effort):
    """Items with more ingredients than the user's cooking effort allows."""
    limit = COOKING_EFFORTS.get(effort, COOKING_EFFORTS['SIMPLE'])['max_ingredients']
    return [
        f'"{item["name"]}" has {len(item["ingredients"])} ingredients but may have at most {limit}'
        for items in library.values()
        for item in items
        if len(item['ingredients']) > limit
    ]


# Portions are fitted to each item's target; an item still this far off after fitting is asked for again.
CALORIE_TOLERANCE = 0.10


def find_calorie_mismatches(library, targets):
    """Grounded items that can't reach their calorie target even with portions fitted (0.5x-2x)."""
    mismatches = []
    for group, items in library.items():
        target = targets[group][0]
        if target <= 0:
            continue
        for item in items:
            calories = item.get('calories')
            if not isinstance(calories, (int, float)) or isinstance(calories, bool) or calories <= 0:
                mismatches.append(f'"{item["name"]}" has no calories; it should be about {target} kcal')
            elif abs(calories - target) / target > CALORIE_TOLERANCE:
                mismatches.append(
                    f'"{item["name"]}" comes to {round(calories)} kcal even with its portions adjusted, but should be '
                    f'about {target} kcal: choose ingredients that can reach it'
                )
    return mismatches


def build_meal_library_prompt(rest_day, fuel_kcal, has_training, diet_pref, effort, allergies, dislikes, feedback=''):
    """
    Ask for a small library of meals instead of 28 separate dishes. Real people rotate a few
    breakfasts and eat last night's dinner for lunch; a short list is also far more likely to
    come back complete and valid.
    """
    cfg = COOKING_EFFORTS.get(effort, COOKING_EFFORTS['SIMPLE'])
    targets = item_targets(rest_day, fuel_kcal)

    def target(group):
        return f"about {targets[group][0]} kcal and {targets[group][1]}g protein"

    groups = [
        f'"breakfasts": exactly {cfg["breakfasts"]} items, each {target("breakfasts")}',
        f'"mains": exactly {cfg["mains"]} items, each {target("mains")}. Each main is cooked for dinner and its '
        'leftovers are eaten for lunch the next day, so it must keep and reheat well (or be good cold)',
        f'"snacks": exactly 2 items, each {target("snacks")}',
    ]
    if has_training and fuel_kcal >= 50:
        groups.append(
            f'"training_fuel": exactly 2 items, each about {targets["training_fuel"][0]} kcal, mostly carbohydrate, '
            'no cooking, easy to eat around a workout (for example a banana and rice cakes)'
        )

    rules = [
        cfg['rules'],
        "Use only common, inexpensive supermarket ingredients. No specialty or hard-to-find products.",
        *FOOD_LIST_RULES,
        'Every "name" is a plain description of the food, like "Rice and Bean Bowl" or "Baked Potato with Beans".',
    ]
    if diet_pref in DIET_RULES:
        rules.append(DIET_RULES[diet_pref])
    restrictions = restrictions_prompt(allergies, dislikes)
    if restrictions:
        rules.append(restrictions)

    prompt = (
        "Create a small set of meals that one person will rotate through a week.\n\n"
        "Return ONLY a JSON object with these keys:\n- "
        + "\n- ".join(groups)
        + f"\n\nEvery item has this exact shape:\n{MEAL_EXAMPLE}\n\nRULES:\n"
        + "\n".join(f"{i + 1}. {rule}" for i, rule in enumerate(rules))
    )
    if feedback:
        prompt += f"\n\n{feedback}"
    return prompt


# The examples avoid every allergen in ALLERGEN_KEYWORDS, so they never pull the model towards one.
MEAL_EXAMPLE = (
    '{"name": "Rice and Bean Bowl", "ingredients": [{"food": "white rice, cooked", "grams": 250}, '
    '{"food": "black beans, canned, drained", "grams": 120}, {"food": "sweet corn, canned, drained", "grams": 80}], '
    '"recipe": ["Microwave the rice", "Stir in the drained beans and corn"]}'
)

FOOD_LIST_RULES = [
    'Build every item only from the FOOD LIST in the system message. Write each ingredient as '
    '{"food": name exactly as in the list, "grams": weight as it goes into the dish}. The list gives kcal per 100 g '
    'after each name: choose the form you would weigh (dry oats, cooked rice from a pouch, raw chicken, canned beans drained).',
    'Do not state calories or macros: they are computed from the list, and the amounts are adjusted to the user\'s targets. '
    'So recipe steps must not repeat quantities.',
]


def ground_item(item, kcal_target, protein_target):
    """
    An item with its nutrition computed from the food table and its portions fitted to its
    targets, or (None, problems) when its ingredients can't be read from the table.
    """
    ingredients, problems = plan_foods.parse_ingredients(item.get('ingredients'))
    if problems or not ingredients:
        return None, [f'"{item.get("name", "an item")}": {p}' for p in (problems or ['no ingredients'])]
    grounded = plan_foods.ground(ingredients, kcal_target, protein_target)
    recipe = item.get('recipe')
    return {
        'name': str(item['name']).strip(),
        'calories': grounded['calories'],
        'macros': grounded['macros'],
        'ingredients': grounded['ingredients'],
        'foods': grounded['foods'],
        'recipe': [str(r) for r in recipe] if isinstance(recipe, list) else [],
    }, []


def ground_library(library, targets):
    """
    Every item of the library grounded in the food table. Items whose ingredients are not in the
    table are dropped and reported; returns (library, problems), library None when a required
    group is left empty.
    """
    grounded, problems = {}, []
    for group, items in library.items():
        kcal, protein = targets[group]
        grounded[group] = []
        for item in items:
            done, item_problems = ground_item(item, kcal, protein)
            problems += item_problems
            if done is not None:
                grounded[group].append(done)
    complete = grounded['breakfasts'] and len(grounded['mains']) >= 2 and grounded['snacks'] \
        and (grounded['training_fuel'] or not library['training_fuel'])
    return (grounded if complete else None), problems


def _valid_item(item):
    return (
        isinstance(item, dict)
        and isinstance(item.get('name'), str) and item['name'].strip()
        and isinstance(item.get('ingredients'), list) and len(item['ingredients']) > 0
    )


def parse_meal_library(content, need_fuel):
    """Parse the LLM reply into {'breakfasts': [...], 'mains': [...], 'snacks': [...], 'training_fuel': [...]}."""
    text = content.strip()
    if text.startswith('```'):
        text = '\n'.join(text.split('\n')[1:-1])
    try:
        data = json.loads(text)
    except json.JSONDecodeError as e:
        print(f"Meal library is not valid JSON: {e}")
        return None
    if not isinstance(data, dict):
        return None

    library = {}
    for group in ['breakfasts', 'mains', 'snacks', 'training_fuel']:
        items = data.get(group, [])
        library[group] = [i for i in items if _valid_item(i)] if isinstance(items, list) else []

    if not library['breakfasts'] or len(library['mains']) < 2 or not library['snacks']:
        print("Meal library is missing required groups")
        return None
    if need_fuel and not library['training_fuel']:
        print("Meal library is missing training fuel")
        return None
    return library


def _combine(snack, fuel):
    """A training day's snack slot: the usual snack plus the workout fuel."""
    def macro(key):
        return (snack.get('macros') or {}).get(key, 0) + (fuel.get('macros') or {}).get(key, 0)

    return {
        'name': f"{snack['name']} + {fuel['name']}",
        'calories': (snack.get('calories') or 0) + (fuel.get('calories') or 0),
        'macros': {'p': macro('p'), 'c': macro('c'), 'f': macro('f')},
        'ingredients': list(snack.get('ingredients', [])) + list(fuel.get('ingredients', [])),
        'foods': list(snack.get('foods', [])) + list(fuel.get('foods', [])),
        'recipe': list(snack.get('recipe', []))
        + [f"Around your workout: {fuel['name']}"]
        + list(fuel.get('recipe', [])),
    }


def build_week(library, training_days):
    """
    Lay the meal library out over the week. Keys "0".."6" are Sunday..Saturday.
    Breakfasts and snacks alternate, each dinner is the next day's lunch, and training
    days add workout fuel to the snack.
    """
    breakfasts, mains, snacks, fuel = (library[k] for k in ['breakfasts', 'mains', 'snacks', 'training_fuel'])
    week = {}
    sessions = 0
    for day in range(7):
        snack = snacks[day % len(snacks)]
        if training_days[day] and fuel:
            snack = _combine(snack, fuel[sessions % len(fuel)])
            sessions += 1
        week[str(day)] = {
            'breakfast': breakfasts[day % len(breakfasts)],
            'lunch': mains[(day - 1) % len(mains)],
            'dinner': mains[day % len(mains)],
            'snack': snack,
        }
    return week


MAX_GENERATION_ATTEMPTS = 3
# Upper bound on calls including ones the provider throttled, so a long outage can't loop
MAX_LLM_CALLS = 8
# The backend waits up to 120 seconds for a meal plan; stay inside that.
GENERATION_TIME_BUDGET_SECONDS = 100
# How long the backend waits for each answer, less a margin: the Chinese is added within it
PLAN_BACKEND_WAIT_SECONDS = 115
SWAP_BACKEND_WAIT_SECONDS = 70
LLM_CALL_TIMEOUT_SECONDS = 45

_MEAL_SYSTEM_START = (
    'You are a practical sports nutritionist who plans food for busy people. Return only valid JSON. '
    'Recipe steps are plain strings. If the user has food allergies, never include those foods or anything '
    'made from them.\n\nFOOD LIST (name (kcal per 100 g)): '
)
MEAL_SYSTEM_PROMPT = _MEAL_SYSTEM_START + plan_foods.FOOD_LIST


def meal_system_prompt(allergies=()):
    """
    The meal system prompt, with the foods an allergy rules out (by tag or keyword) taken off the
    list: told not to use them, the model still did; it cannot pick a food it is not shown. Without
    allergies the prompt is the same for everyone, so its long food list stays in the prompt cache.
    """
    if not allergies:
        return MEAL_SYSTEM_PROMPT
    return _MEAL_SYSTEM_START + plan_foods.food_list(exclude=set(allergies))


def generate_weekly_meal_plan(rest_day, fuel_kcal, training_days, diet_pref, effort, allergies=None, dislikes=None):
    """A week of meals; see _generate_weekly_meal_plan. Tracked as the "meal_plan" task."""
    with telemetry.generation('meal_plan') as gen:
        plan, status = _generate_weekly_meal_plan(
            rest_day, fuel_kcal, training_days, diet_pref, effort, allergies or [], dislikes or [], gen
        )
        gen.finish(status, restricted=bool(allergies or dislikes), effort=effort)
        return plan, status


def _generate_weekly_meal_plan(rest_day, fuel_kcal, training_days, diet_pref, effort, allergies, dislikes, gen):
    """
    Generate the weekly meal plan, trying again (within a time budget) when the LLM is unavailable,
    answers with something unusable, breaks the user's dietary restrictions, uses more ingredients
    than the user's cooking effort allows or misses the calorie targets by a wide margin.

    Returns (plan, status). A plan is only ever returned if it respects the user's allergies and
    foods to avoid: showing an unsafe meal is worse than showing none. Too many ingredients or
    calories being off are not safety problems, so if that is all that is wrong after one more try,
    the better of the two plans is still returned.
    status is 'ok', or why there is no plan: 'llm_unavailable', 'invalid_response' or 'restrictions'.
    """
    has_training = any(training_days)
    need_fuel = has_training and fuel_kcal >= 50
    targets = item_targets(rest_day, fuel_kcal)

    deadline = time.monotonic() + GENERATION_TIME_BUDGET_SECONDS
    feedback = ''
    status = 'llm_unavailable'
    acceptable = None  # a safe plan that only missed calorie or ingredient-count targets
    acceptable_flaws = 0

    attempt = 0  # answers judged so far; a call the provider throttled doesn't use one up
    calls = 0
    while attempt < MAX_GENERATION_ATTEMPTS and calls < MAX_LLM_CALLS:
        remaining = deadline - time.monotonic()
        if remaining < 15:
            print("Meal plan generation ran out of time")
            break
        calls += 1

        content = chat_completion(
            messages=[
                {'role': 'system', 'content': meal_system_prompt(allergies)},
                {
                    'role': 'user',
                    'content': build_meal_library_prompt(
                        rest_day, fuel_kcal, has_training, diet_pref, effort, allergies, dislikes, feedback
                    ),
                },
            ],
            max_tokens=8192,
            temperature=0.7,
            timeout=min(LLM_CALL_TIMEOUT_SECONDS, remaining - 5),
            json_mode=True,
            rate_limit_wait=max(0, min(35, remaining - 20)),
        )
        if content is None:
            status = 'llm_unavailable'
            if last_call.rate_limited:
                print("Meal plan call was rate limited; trying again")
                continue
            attempt += 1
            print(f"Meal plan attempt {attempt}: no answer from the LLM")
            continue
        attempt += 1
        gen.attempt()

        library = parse_meal_library(content, need_fuel)
        if library is None:
            status = 'invalid_response'
            gen.reject('invalid_response')
            print(f"Meal plan attempt {attempt}: unusable answer")
            feedback = (
                "Your previous answer could not be used: it was not one complete JSON object with every "
                "required key filled. Return only the JSON object, complete, and keep each recipe short."
            )
            continue

        library, food_problems = ground_library(library, targets)
        if library is None:
            status = 'invalid_response'
            gen.reject('unknown_foods')
            print(f"Meal plan attempt {attempt}: foods not in the list: {food_problems[:5]}")
            feedback = (
                "Your previous answer used foods that are not in the FOOD LIST, so their nutrition is unknown:\n- "
                + '\n- '.join(food_problems[:10])
                + "\nUse only foods from the list, with names written exactly as listed."
            )
            continue

        plan = build_week(library, training_days)
        violations = find_restriction_violations(plan, allergies, dislikes)
        if violations:
            status = 'restrictions'
            gen.reject('restrictions')
            print(f"Meal plan attempt {attempt} broke dietary restrictions: {violations[:5]}")
            feedback = (
                "Your previous answer was rejected because it broke the user's restrictions:\n- "
                + '\n- '.join(violations[:10])
                + "\nGenerate a completely new set with none of the forbidden foods."
            )
            continue

        # Not safety problems, so they get one more try and then the better answer is used
        effort_flaws = find_effort_mismatches(library, effort)
        calorie_flaws = find_calorie_mismatches(library, targets)
        if effort_flaws:
            gen.reject('effort')
        if calorie_flaws:
            gen.reject('calories')
        if food_problems:
            gen.reject('unknown_foods')
        mismatches = effort_flaws + calorie_flaws + food_problems
        if mismatches and acceptable is None and attempt < MAX_GENERATION_ATTEMPTS:
            acceptable = plan
            acceptable_flaws = len(mismatches)
            print(f"Meal plan attempt {attempt} missed its targets: {mismatches[:5]}")
            feedback = (
                "Your previous answer did not meet the requirements:\n- "
                + '\n- '.join(mismatches[:10])
                + "\nFix these: use fewer ingredients where there are too many, and adjust quantities so every item is close to its calorie target."
            )
            continue
        if acceptable is not None and len(mismatches) > acceptable_flaws:
            print(f"Meal plan attempt {attempt} was no better; using the earlier one")
            return acceptable, 'ok'

        print(f"Meal plan generated on attempt {attempt}: {len(library['breakfasts'])} breakfasts, "
              f"{len(library['mains'])} mains, {len(library['snacks'])} snacks, {len(library['training_fuel'])} fuel")
        return plan, 'ok'

    if acceptable is not None:
        print("Returning the earlier meal plan, which was safe but missed some targets")
        return acceptable, 'ok'
    print(f"No meal plan: {status}")
    return None, status


def _positive_number(value, default):
    return value if isinstance(value, (int, float)) and not isinstance(value, bool) and value > 0 else default


def _clean_request(value):
    """A short wish in plain words of any language: letters, digits, spaces, commas and hyphens."""
    if not isinstance(value, str):
        return None
    text = re.sub(r'\s+', ' ', ''.join(ch if ch.isalnum() or ch in ' ,-' else ' ' for ch in value)).strip()[:80].strip()
    return text or None


# The backend waits up to 75 seconds for a replacement meal.
# ------------------------------------------------------------------ meals in Chinese

MAX_ZH_NAME = 40
TRANSLATE_MAX_SECONDS = 25

_TRANSLATE_PROMPT = (
    "Translate these meals for a Chinese user. For each item give \"name_zh\": the dish name as a Chinese home "
    "cook would write it (short, natural, not word for word), and \"recipe_zh\": each recipe step in plain "
    "Simplified Chinese, the same number of steps in the same order. Do not add or change any food or quantity.\n\n"
    "Return ONLY a JSON object: {\"items\": [{\"id\": 0, \"name_zh\": \"...\", \"recipe_zh\": [\"...\"]}]}\n\nITEMS:\n"
)


def _has_cjk(text):
    return any('\u4e00' <= ch <= '\u9fff' for ch in text)


def add_chinese(meals, timeout):
    """
    Give each meal a "name_zh" and "recipe_zh" alongside its English, in one call. The English stays
    the meal's own text: the allergen and dislike checks ran on it, and it is kept as the fallback.
    An item whose translation doesn't fit (empty, not Chinese, a different number of steps) keeps
    only what did fit; nothing at all is added when the call fails. Returns how many were translated.
    """
    groups = {}
    for meal in meals:
        if isinstance(meal, dict) and isinstance(meal.get('name'), str):
            key = (meal['name'], tuple(str(r) for r in meal.get('recipe') or []))
            groups.setdefault(key, []).append(meal)
    if not groups or timeout < 3:
        return 0
    keys = list(groups)
    items = [{'id': i, 'name': k[0], 'recipe': list(k[1])} for i, k in enumerate(keys)]
    with telemetry.generation('meal_translate') as gen:
        content = chat_completion(
            messages=[
                {'role': 'system', 'content': 'You translate recipes into Simplified Chinese. Return only valid JSON.'},
                {'role': 'user', 'content': _TRANSLATE_PROMPT + json.dumps(items, ensure_ascii=False)},
            ],
            max_tokens=4096,
            temperature=0.2,
            timeout=timeout,
            json_mode=True,
        )
        if content is None:
            gen.finish('llm_unavailable')
            return 0
        gen.attempt()
        try:
            data = json.loads(content)
        except json.JSONDecodeError:
            gen.reject('invalid_response')
            gen.finish('invalid_response')
            return 0
        translated = 0
        for item in data.get('items', []) if isinstance(data, dict) and isinstance(data.get('items'), list) else []:
            if not isinstance(item, dict) or not isinstance(item.get('id'), int) or not 0 <= item['id'] < len(keys):
                continue
            name, recipe = keys[item['id']]
            name_zh = item.get('name_zh')
            recipe_zh = item.get('recipe_zh')
            fields = {}
            if isinstance(name_zh, str) and name_zh.strip() and _has_cjk(name_zh) and len(name_zh.strip()) <= MAX_ZH_NAME:
                fields['name_zh'] = name_zh.strip()
            if isinstance(recipe_zh, list) and len(recipe_zh) == len(recipe) and recipe \
                    and all(isinstance(r, str) and r.strip() and _has_cjk(r) for r in recipe_zh):
                fields['recipe_zh'] = [r.strip() for r in recipe_zh]
            if fields:
                translated += 1
                for meal in groups[(name, recipe)]:
                    meal.update(fields)
        gen.finish('ok' if translated else 'invalid_response', items=len(keys), translated=translated)
        return translated


def _wants_chinese(data):
    return isinstance(data.get('locale'), str) and data['locale'].lower().startswith('zh')


SWAP_TIME_BUDGET_SECONDS = 60


def build_meal_swap_prompt(calories, protein, user_request, avoid_names, diet_pref, effort, is_main, allergies, dislikes, feedback=''):
    cfg = COOKING_EFFORTS.get(effort, COOKING_EFFORTS['SIMPLE'])
    rules = [
        cfg['rules'],
        "Use only common, inexpensive supermarket ingredients. No specialty or hard-to-find products.",
        *FOOD_LIST_RULES,
    ]
    if is_main:
        rules.append("It should keep and reheat well.")
    if diet_pref in DIET_RULES:
        rules.append(DIET_RULES[diet_pref])
    if avoid_names:
        rules.append("It must be clearly different from: " + '; '.join(avoid_names) + '.')
    if user_request:
        rules.append(f'The user asked for this, follow it as far as the other rules allow: "{user_request}".')
    restrictions = restrictions_prompt(allergies, dislikes)
    if restrictions:
        rules.append(restrictions)

    prompt = (
        f"Create ONE meal of about {round(calories / 10) * 10} kcal and {round(protein)}g protein to replace a meal in a weekly plan.\n\n"
        f"Return ONLY a JSON object of this exact shape:\n{MEAL_EXAMPLE}\n\nRULES:\n"
        + "\n".join(f"{i + 1}. {rule}" for i, rule in enumerate(rules))
    )
    if feedback:
        prompt += f"\n\n{feedback}"
    return prompt


def generate_replacement_meal(calories, protein, user_request, avoid_names, diet_pref, effort, is_main, allergies, dislikes):
    """One meal to replace another. Returns (meal, status); a meal is only returned if it respects the user's restrictions."""
    with telemetry.generation('meal_swap') as gen:
        meal, status = _generate_replacement_meal(
            calories, protein, user_request, avoid_names, diet_pref, effort, is_main, allergies, dislikes, gen
        )
        gen.finish(status, restricted=bool(allergies or dislikes), has_request=bool(user_request))
        return meal, status


def _generate_replacement_meal(calories, protein, user_request, avoid_names, diet_pref, effort, is_main, allergies, dislikes, gen):
    feedback = ''
    status = 'llm_unavailable'
    deadline = time.monotonic() + SWAP_TIME_BUDGET_SECONDS
    attempt = 0
    calls = 0
    while attempt < MAX_GENERATION_ATTEMPTS and calls < MAX_LLM_CALLS:
        remaining = deadline - time.monotonic()
        if remaining < 10:
            break
        calls += 1
        content = chat_completion(
            messages=[
                {'role': 'system', 'content': meal_system_prompt(allergies)},
                {
                    'role': 'user',
                    'content': build_meal_swap_prompt(
                        calories, protein, user_request, avoid_names, diet_pref, effort, is_main, allergies, dislikes, feedback
                    ),
                },
            ],
            max_tokens=2048,
            temperature=0.8,
            timeout=min(20, remaining - 2),
            json_mode=True,
            rate_limit_wait=max(0, min(15, remaining - 15)),
        )
        if content is None:
            status = 'llm_unavailable'
            if not last_call.rate_limited:
                attempt += 1
            continue
        attempt += 1
        gen.attempt()

        text = content.strip()
        if text.startswith('```'):
            text = '\n'.join(text.split('\n')[1:-1])
        try:
            meal = json.loads(text)
        except json.JSONDecodeError:
            meal = None
        if not _valid_item(meal):
            status = 'invalid_response'
            gen.reject('invalid_response')
            feedback = "Your previous answer could not be used. Return only one complete JSON object of the required shape."
            continue

        grounded, food_problems = ground_item(meal, calories, protein)
        if grounded is None:
            status = 'invalid_response'
            gen.reject('unknown_foods')
            feedback = (
                "Your previous answer used foods that are not in the FOOD LIST:\n- " + '\n- '.join(food_problems[:5])
                + "\nUse only foods from the list, with names written exactly as listed."
            )
            continue
        meal = grounded

        violations = find_restriction_violations({'0': {'dinner': meal}}, allergies, dislikes)
        if violations:
            status = 'restrictions'
            gen.reject('restrictions')
            print(f"Replacement meal attempt {attempt} broke dietary restrictions: {violations[:3]}")
            feedback = (
                "Your previous answer was rejected because it broke the user's restrictions:\n- "
                + '\n- '.join(v.split('" ', 1)[-1] for v in violations[:5])
                + "\nChoose a different meal with none of the forbidden foods."
            )
            continue

        return meal, 'ok'

    return None, status


COACH_MAX_STEPS = 6


def _coach_llm(messages, tools, tool_choice):
    return llm_message(messages, max_tokens=700, temperature=0.2, timeout=25,
                       rate_limit_wait=10, tools=tools, tool_choice=tool_choice)


@app.route('/api/coach/step', methods=['POST'])
def coach_step():
    """
    The next step of a coach turn: tool calls for the backend to run, or the reply.
    Body: {"context": {...}, "history": [{"role", "text"}], "message": str,
           "steps": [{"calls": [{"id", "name", "arguments"}], "results": {id: result}}], "final": bool}
    """
    body = request.get_json(silent=True)
    if not isinstance(body, dict) or not isinstance(body.get('message'), str) or not body['message'].strip():
        return jsonify({"error": "message is required"}), 400
    if not isinstance(body.get('context') or {}, dict) or not isinstance(body.get('steps') or [], list) \
            or not isinstance(body.get('history') or [], list):
        return jsonify({"error": "invalid body"}), 400
    if len(body.get('steps') or []) > COACH_MAX_STEPS:
        return jsonify({"error": "too many steps"}), 400
    with telemetry.generation('coach_step') as gen:
        result = coach.step(body, _coach_llm, gen)
        if result is None:
            gen.finish('unavailable')
            return jsonify({"error": "unavailable"}), 503
    return jsonify(result)


MAX_IMAGE_B64 = 3_000_000   # about 2.2 MB of JPEG; the app sends about 200 KB
_BASE64 = re.compile(r'^[A-Za-z0-9+/]+={0,2}$')


def _food_llm(messages):
    return chat_completion(messages, max_tokens=1200, temperature=0.1, timeout=40, json_mode=True, rate_limit_wait=10)


@app.route('/api/food/estimate', methods=['POST'])
def food_estimate():
    """
    A draft food log from a photo and/or a description. Nothing is stored here, and the photo is
    never logged. Body: {"image": base64 JPEG (or a data URL), "text": str, "lang": "en" | "zh",
    "portions": the user's earlier photo meals, oldest first: [{"food", "modelGrams", "grams", "corrected"}]}.
    """
    body = request.get_json(silent=True)
    if not isinstance(body, dict):
        return jsonify({"error": "invalid body"}), 400
    image = body.get('image')
    text = body.get('text')
    if image is not None:
        image, error = _clean_image(image)
        if error:
            return error
    text = text.strip()[:300] if isinstance(text, str) and text.strip() else None
    if image is None and text is None:
        return jsonify({"error": "image or text is required"}), 400
    with telemetry.generation('food_estimate') as gen:
        result, status = food.estimate(_food_llm, image, text, body.get('lang'), gen, past=portions.history(body.get('portions')))
        if result is None:
            gen.finish(status)
            if status == 'unavailable':
                return jsonify({"error": "unavailable"}), 503
            return jsonify({"error": "no usable answer"}), 422
        gen.finish('ok', label='food' if result['isFood'] else 'not_food', source='photo' if image else 'text')
    return jsonify(result)


@app.route('/api/food/alternatives', methods=['POST'])
def food_alternatives():
    """
    What a wrongly read food may be instead: {"foods": [names from the nutrition table]}, most likely first.
    Body: {"image": base64 JPEG, "wrong": str, "others": [str]}. Like the photo, nothing is stored or logged.
    """
    body = request.get_json(silent=True)
    if not isinstance(body, dict):
        return jsonify({"error": "invalid body"}), 400
    image, error = _clean_image(body.get('image'))
    if error:
        return error
    wrong = body.get('wrong')
    if not isinstance(wrong, str) or not wrong.strip():
        return jsonify({"error": "wrong is required"}), 400
    others = body.get('others') if isinstance(body.get('others'), list) else []
    others = [o.strip()[:60] for o in others if isinstance(o, str) and o.strip()][:food.MAX_ITEMS]
    with telemetry.generation('food_alternatives') as gen:
        found, status = food.alternatives(_food_llm, image, wrong.strip()[:60], others, gen)
        gen.finish(status if found is None else 'ok')
    if found is None:
        return jsonify({"error": status}), 503 if status == 'unavailable' else 422
    return jsonify({"foods": found})


def _clean_image(image):
    """(base64, None) for an image sent as base64 or a data URL, or (None, an error response)."""
    if not isinstance(image, str):
        return None, (jsonify({"error": "image must be base64"}), 400)
    image = re.sub(r'^data:image/[a-z]+;base64,', '', image.strip())
    if len(image) > MAX_IMAGE_B64:
        return None, (jsonify({"error": "image too large"}), 413)
    if not image or not _BASE64.match(image):
        return None, (jsonify({"error": "image must be base64"}), 400)
    return image, None


MAX_MENU_TEXT = 3000


def _menu_llm(messages):
    return chat_completion(messages, max_tokens=4000, temperature=0.1, timeout=45, json_mode=True, rate_limit_wait=10)


@app.route('/api/menu/read', methods=['POST'])
def menu_read():
    """
    The dishes on a menu with what each holds. Nothing is stored, and neither the photo nor the
    names are logged. Body: {"image": base64 JPEG} or {"text": a pasted menu or a kind of place}.
    """
    body = request.get_json(silent=True)
    if not isinstance(body, dict):
        return jsonify({"error": "invalid body"}), 400
    image, text = None, body.get('text')
    if body.get('image') is not None:
        image, error = _clean_image(body['image'])
        if error:
            return error
    text = text.strip()[:MAX_MENU_TEXT] if isinstance(text, str) and text.strip() else None
    if image is None and text is None:
        return jsonify({"error": "image or text is required"}), 400
    with telemetry.generation('menu_read') as gen:
        result, status = menu.read(_menu_llm, image, text, gen)
        if result is None:
            gen.finish(status)
            return (jsonify({"error": "unavailable"}), 503) if status == 'unavailable' else (jsonify({"error": "no usable answer"}), 422)
        gen.finish('ok', label='menu' if result['isMenu'] else 'not_menu', source='photo' if image else 'text',
                   dishes=len(result['dishes']), unread=len(result['unread']))
    return jsonify(result)


@app.route('/api/menu/choose', methods=['POST'])
def menu_choose():
    """
    The best orders from dishes read before, for what is left for this meal. No model call.
    Body: {"dishes": [...], "budget": {"kcal", "proteinG"}, "allergies": [...], "dislikes": [...]}.
    """
    body = request.get_json(silent=True)
    if not isinstance(body, dict):
        return jsonify({"error": "invalid body"}), 400
    dishes = menu.clean_dishes(body.get('dishes'))
    budget = body.get('budget') if isinstance(body.get('budget'), dict) else {}
    kcal, protein = menu._number(budget.get('kcal'), 50, 5000), menu._number(budget.get('proteinG'), 0, 400)
    if dishes is None or kcal is None or protein is None:
        return jsonify({"error": "dishes and a budget are required"}), 400
    return jsonify(menu.choose(dishes, {'kcal': kcal, 'proteinG': protein}, clean_allergies(body.get('allergies')),
                               clean_dislikes(body.get('dislikes')), named_restrictions))


def _review_llm(messages):
    return chat_completion(messages, max_tokens=60, temperature=0, timeout=10, json_mode=True)


@app.route('/api/review/link', methods=['POST'])
def review_link():
    """
    Which of the coach's notes explains a pattern in the logs: {"link": {"note", "pattern"}}, indexes
    into the lists sent, or null when none does. Body: {"patterns": [{"code", "day"?}], "userNotes": [...]}.
    """
    facts = request.get_json(silent=True)
    if not isinstance(facts, dict) or not all(isinstance(facts.get(k), list) for k in ('patterns', 'userNotes')):
        return jsonify({"error": "patterns and userNotes are required"}), 400
    with telemetry.generation('review_link') as gen:
        link, status = review.link(_review_llm, facts)
        gen.finish(status)
    if status in ('unavailable', 'rejected'):
        return jsonify({"error": status}), 503 if status == 'unavailable' else 422
    return jsonify({"link": link})


class TracedPool(ThreadPoolExecutor):
    """Work done in another thread is logged under the request it belongs to."""
    def submit(self, fn, /, *args, **kwargs):
        return super().submit(copy_context().run, fn, *args, **kwargs)


# Two or three partners decide at once, plus the coach and the reading for danger
_squad_pool = TracedPool(12, thread_name_prefix='squad')
# Its own threads: the work above waits for these
_hedge_pool = TracedPool(32, thread_name_prefix='hedge')


def hedged(call, patience, attempts=3):
    """
    The first real answer of a few identical calls. About one request in five sits in the provider's queue for ten
    seconds or more, whatever else we send, while the next one is answered at once: another is sent whenever nothing
    has come back for `patience` seconds or a call failed, and whichever answers first counts.
    """
    running, left = set(), attempts
    while running or left:
        if left:
            running.add(_hedge_pool.submit(call))
            left -= 1
        done, running = wait(running, timeout=patience if left else None, return_when=FIRST_COMPLETED)
        answer = next((f.result() for f in done if f.result() is not None), None)
        if answer is not None:
            return answer
    return None


def squad_llm(messages, tools, tool_choice):
    """One decision of a partner or the coach: thinking only where it has something to decide."""
    thinks = squad.worth_thinking(tools)
    return hedged(lambda: llm_message(messages, max_tokens=4000, temperature=1.0, timeout=25, rate_limit_wait=5, tools=tools, tool_choice=tool_choice,
                                      thinking='enabled' if thinks else 'disabled'), 5 if thinks else 3)


def squad_json(prompt, content):
    """A yes, no or label with its reason, or {} when the model did not answer. Reading for danger, and for wrong training, gets time to think."""
    careful = prompt in (distress.PROMPT, squad.FACTS)

    def ask():
        text = chat_completion([{'role': 'system', 'content': prompt}, {'role': 'user', 'content': content}], max_tokens=2500 if careful else 300, temperature=0, timeout=20 if careful else 12, json_mode=True,
                               rate_limit_wait=3, thinking='enabled' if careful else 'disabled')
        try:
            found = json.loads(text)
            return found if isinstance(found, dict) else None
        except (TypeError, ValueError):
            return None

    return hedged(ask, 5 if careful else 3) or {}


@app.route('/api/squad/step', methods=['POST'])
def squad_step():
    """
    One round of the training squad (squad_live.py): {"beats", "more", "memory"}, or {"danger": kind} when what
    the user typed may mean they are in danger, in which case no character answers.
    """
    body = request.get_json(silent=True)
    if not isinstance(body, dict) or body.get('kind') not in squad_live.KINDS:
        return jsonify({"error": "invalid kind"}), 400
    partners = body.get('partners')
    if not isinstance(partners, list) or not 1 <= len(partners) <= 2 or len(set(map(str, partners))) != len(partners) or any(p not in squad.PARTNERS for p in partners):
        return jsonify({"error": "invalid partners"}), 400
    if body['kind'] == 'direct' and body.get('with') not in partners:
        return jsonify({"error": "invalid partner"}), 400
    room = body.get('room') or []
    if not isinstance(room, list) or any(not isinstance(b, dict) or b.get('who') not in ('user', 'coach', *squad.PARTNERS) for b in room):
        return jsonify({"error": "invalid room"}), 400
    with telemetry.generation('squad_step') as gen:
        result = squad_live.step(body, squad_llm, squad_json, _squad_pool)
        if result is None:
            gen.finish('unavailable')
            return jsonify({"error": "unavailable"}), 503
    return jsonify(result)


@app.route('/api/squad/draw', methods=['POST'])
def squad_draw():
    """The moves for a message already sent: {"steps"}. Body: {"partners", "memory", "room", "beat": {"who", "stage", "say", "prop"}}."""
    body = request.get_json(silent=True)
    beat = body.get('beat') if isinstance(body, dict) else None
    if not isinstance(beat, dict) or beat.get('who') not in (body.get('partners') or []) or beat['who'] not in squad.PARTNERS or not isinstance(beat.get('stage'), str) or not beat['stage'].strip():
        return jsonify({"error": "a partner's beat with a stage is required"}), 400
    with telemetry.generation('squad_draw') as gen:
        result = squad_live.draw(body, squad_llm, squad_json)
        gen.finish('ok' if result['steps'] else 'rejected')
    return jsonify(result)


@app.route('/api/meal-swap', methods=['POST'])
def meal_swap():
    """
    One replacement meal. Responds with {"meal": {...}, "status": "ok"} or a null meal and the reason.
    """
    data = request.get_json(silent=True) or {}
    avoid_names = [n.strip()[:80] for n in data.get('avoidNames', []) if isinstance(n, str) and n.strip()][:8] \
        if isinstance(data.get('avoidNames'), list) else []
    diet_pref = data.get('dietPref') if data.get('dietPref') in ('BALANCED', 'HIGH_PROTEIN', 'VEGETARIAN', 'NO_PREFERENCE') else 'BALANCED'
    effort = data.get('cookingEffort') if data.get('cookingEffort') in COOKING_EFFORTS else 'SIMPLE'

    started = time.monotonic()
    meal, status = generate_replacement_meal(
        _positive_number(data.get('calories'), 500),
        _positive_number(data.get('proteinG'), 30),
        _clean_request(data.get('request')),
        [''.join(ch if ch.isalnum() or ch in ' &+-' else ' ' for ch in n) for n in avoid_names],
        diet_pref,
        effort,
        data.get('slot') in ('lunch', 'dinner'),
        clean_allergies(data.get('allergies')),
        clean_dislikes(data.get('dislikes')),
    )
    if meal and _wants_chinese(data):
        add_chinese([meal], min(TRANSLATE_MAX_SECONDS, SWAP_BACKEND_WAIT_SECONDS - (time.monotonic() - started)))
    return jsonify({'meal': meal, 'status': status}), 200


@app.route('/api/plan/rebalance', methods=['POST'])
def plan_rebalance():
    """
    Repair a day that went off plan: rescale the meals still to eat so the day lands near its
    target. No model call: the food table and the solver decide. Body: {"meals": {slot: planned
    meal}, "eatenKcal", "eatenProteinG", "targetKcal", "targetProteinG"}.
    """
    body = request.get_json(silent=True)
    if not isinstance(body, dict) or not isinstance(body.get('meals'), dict):
        return jsonify({"error": "invalid body"}), 400
    meals = {slot: m for slot, m in body['meals'].items() if slot in ('breakfast', 'lunch', 'dinner', 'snack') and isinstance(m, dict)}
    numbers = {}
    for key in ('eatenKcal', 'eatenProteinG', 'targetKcal', 'targetProteinG'):
        value = body.get(key, 0)
        if not isinstance(value, (int, float)) or isinstance(value, bool) or not 0 <= value <= 20000:
            return jsonify({"error": f"{key} must be a number from 0 to 20000"}), 400
        numbers[key] = float(value)
    result = plan_foods.rebalance(meals, numbers['eatenKcal'], numbers['eatenProteinG'], numbers['targetKcal'], numbers['targetProteinG'])
    return jsonify(result)


@app.route('/health', methods=['GET'])
def health_check():
    return jsonify({"status": "ok"}), 200


@app.route('/internal/metrics', methods=['GET'])
def internal_metrics():
    """
    Roll-up of model calls and generations since the process started: success rates, why answers
    were rejected, latency percentiles, tokens and cost. Needs the internal token like every other
    route; the backend shows it on its admin AI-quality endpoint.
    """
    snapshot = telemetry.metrics.snapshot()
    snapshot['model'] = LLM_MODEL
    snapshot['provider'] = telemetry._provider(LLM_BASE_URL)
    snapshot['thinking'] = LLM_THINKING or None
    snapshot['reasoning_effort'] = LLM_REASONING_EFFORT if _send_reasoning_effort else None
    return jsonify(snapshot), 200


@app.route('/api/meal-plan', methods=['POST'])
def meal_plan():
    """
    Meals for a week whose calorie and macro targets were computed by the backend.
    Responds with {"weeklyMealPlan": {...}, "status": "ok"}, or with a null plan and the reason
    in "status" when none could be made.
    """
    data = request.get_json(silent=True) or {}

    rest = data.get('restDay') if isinstance(data.get('restDay'), dict) else {}
    rest_day = {
        'calories': _positive_number(rest.get('calories'), 2000),
        'proteinG': _positive_number(rest.get('proteinG'), 100),
    }
    fuel_kcal = _positive_number(data.get('trainingFuelKcal'), 0)
    training_days = data.get('trainingDays')
    if not (isinstance(training_days, list) and len(training_days) == 7):
        training_days = [False] * 7
    training_days = [bool(d) for d in training_days]

    diet_pref = data.get('dietPref') if data.get('dietPref') in ('BALANCED', 'HIGH_PROTEIN', 'VEGETARIAN', 'NO_PREFERENCE') else 'BALANCED'
    effort = data.get('cookingEffort') if data.get('cookingEffort') in COOKING_EFFORTS else 'SIMPLE'

    started = time.monotonic()
    weekly_meal_plan, status = generate_weekly_meal_plan(
        rest_day, fuel_kcal, training_days, diet_pref, effort,
        allergies=clean_allergies(data.get('allergies')),
        dislikes=clean_dislikes(data.get('dislikes'))
    )
    if weekly_meal_plan and _wants_chinese(data):
        meals = [m for day in weekly_meal_plan.values() for m in day.values()]
        add_chinese(meals, min(TRANSLATE_MAX_SECONDS, PLAN_BACKEND_WAIT_SECONDS - (time.monotonic() - started)))
    return jsonify({'weeklyMealPlan': weekly_meal_plan, 'status': status}), 200


if __name__ == '__main__':
    print(f"\nMeal service starting (model: {LLM_MODEL} at {LLM_BASE_URL}, thinking: {LLM_THINKING or 'provider default'})")
    port = int(os.environ.get('PORT', 5001))
    app.run(host='0.0.0.0', port=port, debug=False)
