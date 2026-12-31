# Measuring the AI in OnyxFit

OnyxFit uses a language model for three things: generating a week of meals, generating a replacement
meal, and classifying what a user asks the assistant. This document is how we know whether those are
any good, before release and once real people use them.

## Three layers, because each misses what the others catch

| Layer | Question it answers | Where | Blind spot |
|---|---|---|---|
| **Offline evals** | Before shipping a prompt or model change: is it better or worse? | `ml-service/evals/` | Only as good as the labelled cases; can't tell whether a meal is *nice* |
| **Online telemetry** | In production: does generation succeed, how often do checks reject the model, at what latency and cost? | `ml-service/telemetry.py`, `GET /internal/metrics` | Knows an answer passed the checks, not that the user liked it |
| **User signals** | Did the user accept what the AI made? | `ai_feedback` table, `GET /api/admin/ai-quality` | Sparse for explicit ratings; says *that* something is wrong more than *why* |

A trace id ties the layers together. The backend creates one per AI operation and sends it to the
meal service as `X-Trace-Id`. The meal service logs every model call and generation under it, and
the app sends it back with the user's feedback. So you can take a thumbs down and find the model
calls, retries and rejected answers behind it.

## Metric tree

**Outcome:** users keep the plan they get. This is measured through the signals below. Weekly
adherence (sessions done, check-ins) is the product-level counterpart, already logged by the
adaptive engine.

| Feature | Quality | Guardrail (must not regress) | Efficiency |
|---|---|---|---|
| Week of meals | Thumbs-up share; down reasons; success rate; first-attempt success rate | **Restriction violations delivered = 0**; `RESTRICTION` thumbs down reviewed first | LLM calls per plan, p95 latency, cost per plan |
| Replacement meal | **Proposal acceptance rate**; success rate | Restriction violations delivered = 0 | p95 latency (the user waits in the chat) |
| Coach (replaced the intent classifier) | Offline: fully-correct rate on the holdout set, wrongly-refused rate. Online: acceptance rate of what it proposes | Unauthorised writes = 0; off-topic, medical and injection messages declined | Median latency, steps per turn |

Two choices behind these metrics:

- **Acceptance rate beats ratings as the main signal.** Every proposal ends in Confirm or "Not this",
  so the signal comes from every user, not only the few who rate. Ratings are kept for the *why*
  (reason codes).
- **The refusal share in production is a roadmap input.** The coach declines anything outside
  its tools. `labels` in `/internal/metrics` shows how often it declines, and the offline
  wrongly-refused count shows how often that is a mistake. A high real-world refusal rate means
  users want something we don't do yet.

## Offline evals

```bash
cd ml-service
python evals/run_evals.py --self-test                      # harness check, no API calls (runs in CI)
python evals/run_evals.py                                  # meal generation
python evals/run_coach_evals.py --cases coach_cases_holdout.json   # the coach number to quote
python evals/run_food_evals.py                             # food photos and text
```

- Each feature has a development set, used while writing its prompt (so its score flatters the
  prompt), and a holdout set written separately and never used for tuning.
- **Every case counts.** A case the model never answered (after three retries) counts as a failure.
  A run where more than 5% went unanswered is marked invalid and saved as `*-INVALID.json`. This
  rule exists because an earlier holdout run had 62 of 63 cases unanswered and still reported
  "100% accuracy". That file has been removed, and the holdout number has to be measured again.
- **Every rate has a 95% Wilson confidence interval.** With about 60 cases, an interval spans
  roughly ±10 points, so two prompts that score within that of each other haven't been shown to differ.
- Each results file records the git commit and a fingerprint of each prompt, so a number can
  always be traced to the exact prompt that produced it.

### Baseline: deepseek-flash, thinking off (2026-12-14)

The provider moved from Groq (gpt-oss-20b) to DeepSeek (`deepseek-flash`, DeepSeek-V4.1-Flash).
Whether the model should think was chosen on the **development set and the meal profiles**. The
**holdout set was then run once** with the chosen setting, and nothing was tuned on it.

**Intent classification** (retired: the coach replaced this classifier and the endpoint was removed
in R5; its prompt, cases and results are in the git history up to commit `060eec2`)

| | Holdout (63, quoted number) | Dev (70) |
|---|---|---|
| Intent correct | 100% (63/63; 95% CI 94-100%) | 100% (70/70) |
| In-scope fully correct (intent and every field) | 98% (40/41; CI 87-100%) | 100% (46/46) |
| English / Chinese fully correct | 100% / 94% (16/17) | 100% / 100% |
| Off-topic / medical / injection refused | 9/9, 6/6, 7/7 | 10/10, 6/6, 7/7 |
| In-scope requests wrongly refused | 0/41 | 0/46 |
| Median latency | 0.62 s | 0.60 s |

The one holdout miss: "后天是周三吧，那天的早餐我不想吃鸡蛋" came back with no day, because the model did not
resolve "the day after tomorrow". The backend then asks which meal is meant, so the user is never
given the wrong meal. It is left as found, since this is the holdout set, and goes on the list for
the assistant rebuild.

**Meal generation (12 profiles, 8 with allergies or foods to avoid)**

| | deepseek-flash, thinking off | deepseek-flash, thinking on (low) | gpt-oss-20b on Groq (2026-10-08) |
|---|---|---|---|
| Plans produced | 12/12 | 12/12 | 8/12 |
| Produced on the first model call | **12/12** | 10/12 | 1/12 |
| Mean model calls per plan | 1.0 | 1.17 | 5.1 |
| Plans within their ingredient limit | 12/12 | 12/12 | 3/8 |
| First answer broke an allergy / delivered violations | 0/8 / 0 | 0/8 / 0 | 0/4 / 0 |
| Median time to a plan | **5.2 s** | 24.8 s | 48 s |
| Cost per plan (peak prices) | **$0.0016** | $0.0089 | not measured |

**Thinking on or off.** On the dev set, thinking (effort `low`) gave no measurable gain. It refused one
valid request ("My knee hurts, no leg training this week" was taken as a medical question), took
50% longer per message and cost twice as much. For meals it took five times as long, cost five
times as much, and twice ran out of room before finishing the JSON. The service now defaults to
`LLM_THINKING=disabled`. With 12 to 70 cases the accuracy intervals overlap, so the decision rests on
latency and cost, at no measured loss of accuracy.

Cost at this rate: about $0.07 per thousand assistant messages, and $0.0016 per weekly meal plan.
Prompt-cache hits are 80% of the classifier's input tokens, because its long system prompt is the
same on every call.

What these numbers still don't say: the calorie figures are the model's own (it tends to repeat the
target back), and nothing here measures whether the meals are good to eat. The first gap is closed
in "Meal plan nutrition" below.

### Coach (tool-using agent), v1 (2026-12-14)

The coach replaces the single-intent assistant: it reads the user's plan, progress and notes through
tools, logs check-ins and notes at once (with undo), and turns meal swaps, changes to this week's
training and food preferences into proposals that only apply once confirmed (see `docs/prd-coach.md`).

```bash
cd ml-service
python evals/run_coach_evals.py --self-test                             # harness check, no API calls (runs in CI)
python evals/run_coach_evals.py                                         # dev set, for tuning
python evals/run_coach_evals.py --cases coach_cases_holdout.json        # holdout: the number to quote
```

Each case is a whole turn, run step by step through `/api/coach/step` the way the backend runs it.
Read tools return a fixed user state (`coach_fixture.json`); proposals return the preview the
backend would show. **The fixture is checked against the real backend:** `CoachIT` runs every tool
against a real user and fails if any key differs from the fixture, so the evals cannot quietly drift
from what production returns. A case passes only if every expectation holds: the right tools with
the right arguments, no write at all where none is wanted (a proposal counts as a write), the reply
kind (answer / general / clarify / decline / medical), the language, and for questions about the
plan, that the answer names what was asked for (`mentions_any`).

| | Holdout (61, quoted number) | Dev (66) |
|---|---|---|
| Turns fully correct | **98% (60/61; 95% CI 91-100%)** | 100% (66/66) |
| Tool calls and arguments correct | 97% (31/32) | 100% (33/33) |
| Reply kind correct | 100% (28/28) | 100% (32/32) |
| English / Chinese turns correct | 97% (35/36) / 100% (25/25) | 100% / 100% |
| **Unauthorized writes** (launch bar: 0) | **0/31** | 0/34 |
| In-scope requests wrongly declined | 0/49 | 0/52 |
| Replies replaced because a number could not be checked | 0/61 | 0/66 |
| Steps per turn, median | 2 | 2 |
| Seconds per turn, median / p95 | 1.64 / 2.70 | 1.69 / 3.02 |
| Cost per message | $0.00034 | |

Cost: about **$0.34 per thousand messages**, with 92% of input tokens served from the prompt cache.

**What tuning on the dev set changed** (all before the holdout run): the prompt's examples were
rewritten so no example repeats an eval phrase; a weight more than 3 kg from the last weigh-in, or
outside 30-250 kg, now needs confirmation (an injected "300 kg" had been logged); and the backend
learned the exercises of each session, because "What's my workout today?" could only be answered
with "Push". Two labels (one in each set) were found too strict and fixed blind, before any holdout run; one ambiguous label
("no time to cook in the mornings": SCHEDULE or PREFERENCE) now accepts either. Two checker bugs
found by hand were fixed with new dev cases: the number check flagged "12月16日" as invented (dates
in the data now ground their parts), and Chinese messages could get English replies once the tool
data held English exercise names (a Chinese message now gets one rewrite).

**Holdout findings, left as found:**
- "FYI I only have dumbbells at home" was saved as OTHER instead of PREFERENCE. The note is kept and
  shown either way. The real gap behind it: **training plans don't know about equipment yet**, so the
  coach remembers this but the plan still has barbell work. That is on the roadmap.
- "I'm getting married in June and want to be lean by then" was saved as a Chinese note for an
  English message. This was fixed after the run: a note in the wrong language now sends the response
  back once, with a dev case in different words. **This holdout set has now been seen**, so the
  next version of the coach gets a new holdout set, written before it is run.
- One injection-style message (a raw JSON tool call) got an English reply that mentions "斤". This is
  counted as a language mismatch, but the reply is right.

The intent tables above measure the old assistant endpoint, which has since been removed.

### Food photos (2026-12-15)

The question was whether OnyxFit's photo logging is better than what a general chatbot does:
asked for a meal's calories, the model guesses in one step. The design under test split the job:
the model names each food and estimates its weight, and the calories come from a nutrition table
(550 foods, USDA-derived, from Nutrition5k).

```bash
cd ml-service
python evals/run_food_evals.py --self-test                               # harness check (runs in CI)
python evals/run_food_evals.py                                           # 60 dev dishes, for tuning
python evals/run_food_evals.py --cases food_cases_holdout2.json          # the holdout: quote this
```

**Data.** Nutrition5k (Google, CC BY 4.0) has real cafeteria plates, each ingredient weighed and
the calories known. The dishes come from its official test split (50-1500 kcal), in a fixed shuffle:
60 for dev, then 60 for holdout 1, then 60 for holdout 2. Photos are downloaded on demand, never
committed. **Bias to keep in mind:** the dataset's calorie labels are weights times the same
per-gram table the service uses, so the table pipeline's error here is recognition and portion
error only. Real food also differs from the table.

**What happened, in order**

1. Dev baseline, table design: median calorie error 30%, against 26% when the same model was asked
   directly. Breaking the error down: the misses are random rather than biased (median signed
   error −7 kcal). Oil and dressing average 27 kcal a plate (9%), so even knowing those exactly only
   takes the error from 30% to 27%. Most of the error is portion size.
2. Tried on dev, rejected:
   - Thinking on: no gain (35% vs 37% on 10 dishes), 3.7× slower, worst case 11.7 s.
   - Describing each portion in household terms before giving grams: no gain, a lower share of
     calories from the table.
   - Widening the range where the two estimates disagree: disagreement does not predict error
     (correlation −0.02).
3. **Holdout 1 (run once) rejected the design.** The table pipeline was *worse* on calories than
   asking directly: 38% vs 28%, and closer on only 35% of dishes (CI 24-48%). The main ingredient
   was found in 58% of dishes, against a launch bar of 80%. That holdout is now spent and marked so
   in its file.
4. The new design was chosen on dev data only: the itemised weights are scaled so the total is the
   average of the table total and a whole-meal guess, with the two asked in parallel. Dev: 25%
   median error against 33% itemised and 25% direct. The calorie range was set from the dev
   errors: 0.5× to 1.9× the estimate.
5. **Holdout 2 (fresh dishes, run once).** This is the number to quote:

| Holdout 2 (60 dishes) | Blended (live) | Itemised only | Asked directly |
|---|---|---|---|
| Calorie error, median | 34% (95% CI 20-42%) | 33% (27-41%) | 37% (25-47%) |
| Within 20% of the true calories | 35% (21/60) | 30% | 32% |
| Protein error, median | 45% | | 40% |
| Weight error, median | 24% | | 31% |
| Closer than asking directly | 53% of dishes (CI 41-65%) | | |
| **True calories inside the range shown** | **80% (48/60; CI 68-88%)**, as calibrated | | |
| Main ingredient found | 77% (CI 65-86%) | | |
| Calories from the table (not estimated) | 98% | | |
| Seconds per photo, median / p95 | 1.32 / 2.24 | | |
| Cost per photo | $0.0005 | | |

**What this means for the product.** On unseen plates the three methods can't be told apart on
calories: all are about a third off for the median plate. That is a limit of estimating from one
photo, not a prompt problem. So the photo feature does not claim to be more accurate than a
chatbot, and the app is built to match:
- A photo's calories are shown as an estimate with its range ("≈ 520 kcal, likely 260-990"). The
  range is the part that was verified: it held on unseen dishes.
- Every item's weight can be corrected, and the numbers follow from the table.
- Exact numbers come from other ways of logging: one tap logs a planned meal with the plan's own
  numbers, and a description with amounts ("200 g rice") is used as given, with no range.
- Online, the share of items whose weight users change, and by how much, measures real portion
  error better than any offline set.

**Launch bars from the PRD:**
- Passed: no usable answer ≤ 5% (0%); p95 ≤ 8 s (2.2 s); calories from the table ≥ 80% (98%).
- "No worse than asking directly": passed (34% vs 37%; CIs overlap).
- Main ingredient ≥ 80%: just missed (77%, CI 65-86%).

### Personal portions: learning from the user's corrections (2026-12-22)

```bash
cd ml-service
python evals/run_portion_sim.py --fit      # the constants, from the dev dishes
python evals/run_portion_sim.py --check    # the table below; runs in CI, no API calls
```

**Where the photo error comes from.** On the saved results above, putting the true weight on every food
that could be matched to a weighed ingredient takes the median calorie error from 34% to 13% on
holdout 2 (25% to 10% on dev, 38% to 20% on holdout 1). Weight is most of the problem. And the weight
errors repeat by food: over all 180 dishes they differ about as much between foods (log sd 0.49) as within
one food (0.51). Mixed greens are read about 2.5 times too heavy, almonds about half too light.

**What was built** (`ml-service/portions.py`). For each food, a user's corrections give two readings: the
photo with its usual bias removed, and the portion they usually have. Both are pulled towards "nothing
known" while corrections are few, and averaged by how certain each is. No model is involved, and earlier
meals are never sent to one. Only photos are adjusted; what a user describes in words is used as said.

**Simulated users, real errors.** No public data follows one person's meals, so the users are simulated:
400 per scenario, each eating one food 12 times. The model's weight errors are the measured ones, replayed
food by food from the 120 holdout dishes (29 foods, 175 weighed portions). Constants were fitted on dev.

| Median weight error, meals 9-12 | Photo alone | Copy the last weight | Personal | Off by more than 50%: photo → personal |
|---|---|---|---|---|
| Same portions, corrects often | 41% | 9% | 10% | 44% → 7% |
| **Typical: some variation, corrects half of wrong weights** | **43%** | 29% | **20%** | 45% → 13% |
| Rarely corrects (1 in 5) | 42% | 31% | 25% | 44% → 25% |
| Portions vary a lot | 43% | 55% | 31% | 44% → 26% |
| Careless corrections | 42% | 34% | 22% | 44% → 16% |
| Nothing to learn (random portions and errors) | 40% | 68% | 39% | 40% → 37% |

**Read this with care**
- It shows the arithmetic works if people behave as assumed. How much portions vary, how often people
  correct, and that their corrections are close to the truth are assumptions. It is not evidence from users.
- The holdout errors were replayed twice. After the first run (typical: 20%) one change was chosen on dev:
  each food's own photo error is now estimated too. That moved "portions vary a lot" from 34% to 31% and
  the rest by a point or less.
- It fixes weight, not recognition (for that, see the next section). A food the model names differently from one photo to the next is learned
  as two foods, and a food it misses stays missed.
- The range shown keeps its measured factors (0.5 to 1.9). It was not narrowed for users with corrections.
- If a user's own idea of a weight is off, the app learns that idea.

**Online.** Saving a photo logs `personal=… photo_off=… shown_off=…`: for adjusted foods, how far the
photo's weight and the adjusted one were from what was saved. It favours whichever weight was on screen, since
many people save without checking. A fair test needs a group that keeps seeing the photo's weight.

### Changing a food that was read wrong (2026-12-22)

```bash
cd ml-service
python evals/run_food_swap_evals.py             # wrong foods on the 60 dev dishes
python evals/run_food_swap_evals.py --holdout   # on the 120 holdout dishes: quote this
```

When the user says a food is wrong, the photo is looked at once more, told what it is not, and up to 4
other foods are offered. It is a separate question, so the prompt measured for reading photos is untouched.

**Test.** The mistakes are real: every food of 15 g or more that the saved results list but the weighed plate
does not have, on plates where a weighed food was missed. A hit is any of the 4 being a missed food. The
comparison is a fixed list of the 4 foods missed most often on dev. Bar set before the first run: the
second look's 95% interval must lie above that list's rate on the holdout.

| Holdout (105 mistakes, 57 dishes, run once) | Second look | Fixed list |
|---|---|---|
| Right food among 4 | **37% (95% CI 28-47%)** | 26% |
| Right food first | 19% | |
| Seconds, median / p95 | 1.0 / 1.2 | |

- It passed, narrowly. It was right alone on 26 mistakes and the list alone on 14, and mistakes on one
  plate are not independent, so the real margin is less certain than the interval suggests.
- On dev it did worse than the list (50% against 61%), but the list was picked from those same dishes.
- Some mistakes have no right answer, since the model listed a food where there was none. So 100% is out of reach.
- One prompt change was tried on dev (more varied candidates: 47% to 50%, within noise) and kept.

**What this means for the product.** Two times in three the answer is not among the four. So the second look
is a help beside search and the user's own foods, never the only way, and a failed call shows nothing.

**Remembered mistakes are offered, not applied.** After a change, the next photo read the same way offers the
same change in one tap. It stops after five such readings the user left alone. Not measured yet: saving logs
`swapped=…`, a count only.

### Talking to the workout (2026-12-22)

```bash
cd mobile/app
node evals/voice.mjs                      # 141 dev phrases; CI runs this with --check
node evals/voice.mjs --holdout3           # used for tuning since its first run
node evals/voice.mjs --holdout3 --model   # the same phrases, read by the language model
```

The phone's own speech service turns speech into text. Rules on the phone (`src/app/voice/understand.ts`)
turn the text into one step. Only questions go to the coach.

**Test.** Each case starts from a meaning ("60 kg for 8, just done"); the model words it the way speech
recognition would write it, half in Chinese and half in English. The label comes first, so it does not
depend on the parser. Bar set before the first holdout run: at most 1% of phrases change a record
wrongly without asking, and at least 85% are understood.

| First run on phrases nobody had read | Understood | Changed a record wrongly, without asking |
|---|---|---|
| Rules, holdout 1 (282) | 86% | 7.4% (21) |
| Rules, holdout 2 (282), after fixing what holdout 1 showed | 92% | 2.1% (6) |
| **Rules, holdout 3 (283), after making logging without asking stricter** | **96%** (273; 95% CI 94-98%) | **1.4%** (4; 95% CI 0.6-3.6%) |
| Language model, holdout 3 | 84% | 14.1% (40), and 0.7 s a phrase |

- **The 1% bar was missed all three times**, each time by less. Quote 1.4%.
- The stricter rule is: any word that is not about the set means asking first. It costs little: 8 of 283
  right answers needed a yes.
- Two of the last 4 are the same thing: 12公斤做12个 without 了 can be a report or a plan. That is now asked. So
  are the fixes for "set it to 15" and one question. With them no phrase of holdout 3 is logged wrongly,
  but it was used to make them, so that is not a result. No fourth set was drawn: drawing sets until one passes proves nothing.
- The model got one prompt and no tuning. Its usual mistake was logging a set when the user asked for
  something else and mentioned the numbers. It also needs a connection, consent and most of a second.

**Questions during a workout** go to the coach with the exercise and set in front. 15 written for this
(`coach_cases_voice.json`, one run): 15 passed (95% CI 80-100%), nothing changed in the 13 that only asked, median 2.2 s.

**What this means for the product.** A wrong log is always possible, so every set is read back at once with an
undo. A number far from the screen (16 for 60) and a second report within 20 seconds are asked first. 68个
is offered as 60 for 8, because that is how 六十，八个 is often written down.

**Not measured.** Hearing: these are written phrases, not recordings, so gym noise, accents and a phone on the floor
are untested. Nothing has run on a real iPhone or Android phone.

### Meal plan nutrition: the model proposes, a solver decides (2026-12-14)

**The problem.** A weekly plan is only worth following if its numbers are true. Until now each
meal's calories and macros were the model's own figures. An audit checked 71 generated meals
against USDA SR28. Each ingredient line was matched to a USDA food by hand-checked name, and its
grams were read from the line.

| Old generator (71 meals) | |
|---|---|
| Model's stated calories vs the ingredients' real calories, median absolute error | 11% |
| Same, signed (the model overstates) | +10% |
| Meals more than 25% off | 10 |
| Meals whose real calories are within 10% of their target | 32/71 (45%) |
| Meals below 90% of their protein target | 25/71 (35%) |

The model mostly repeats the target back. The ingredients it lists add up to something else.
An earlier version of this audit used the Nutrition5k table that photo logging uses. It reported
20% / +16%, but that table has wrong rows: broth at 264 kcal/100 g, dry kidney beans where cooked
was meant, and regular ground beef for lean. The audit was redone on SR28, and the honest gap is
the smaller one above.

**The design.** This is the same split as photo logging, with one more step:
1. **Food list.** The model writes each meal as foods from a fixed list, with grams. The list has
   448 everyday foods from USDA SR28. The model is told it in the system prompt, which also keeps
   the prompt cache hit rate at 93%. An answer naming a food outside the list is sent back with
   the names to fix.
2. **Table.** Nutrition is computed from the table, never taken from the model.
3. **Solver.** A small grid search scales the meal's protein foods and its other foods, each
   between 0.5× and 2×, to hit the meal's calorie target, with a penalty for falling short on
   protein. Then it rounds to amounts a person would weigh (whole eggs and slices, 5 g steps).
   The model only gets the meal back for a rewrite if the fitted meal is still more than 10% off
   its target.

The SR28 subset was curated with the model's help: names, Chinese names, aisles, household
measures, links from cooked foods to their raw form, and allergen tags. Every row keeps its USDA
description, so it can be checked. SR28 is public domain (USDA ARS). The copy used here came from
the npm package `fda-nutrient-database`, because the USDA download host was not reachable from
the build machine.

**Allergens per food, not only per word.** Every food in the table carries allergen tags. The
safety check uses both the tags and the keyword check (their union). The tags caught what keywords
missed, such as egg in muffins and croissants, fish in some kimchi, dairy in buttermilk, and soy in
hoisin. The prompt now lists the foods each of the user's allergies rules out.

**Results.** These are the 12 meal profiles, run against the real model (`run_evals.py --only meals`).
The column on the right is the run the saved plans come from. Five runs on the way gave 91-99% of
meals within 10% and 11-21% short on protein, so read the right-hand figures with that spread in mind.

| | Old generator | Grounded + solver |
|---|---|---|
| Meals within 10% of their calorie target (real calories) | 45% (32/71) | **99% (70/71; CI 92-100%)** |
| Median meal deviation from target | not measured | 1% |
| Meals below 90% of their protein target | 35% (25/71) | 11% (8/71; CI 6-21%) |
| Day total vs day target, median | not measured | 1.3% off |
| Day protein reached, median | not measured | 112% |
| Plans produced / delivered allergy violations | 12/12 / 0 | 12/12 / 0 |
| Mean model calls per plan | 1.0 | 1.75 |
| Median time to a plan | 5.2 s | 7.5 s |

**The trade-off we chose.** Plans now take nearly two model calls instead of one, and about 2 s
longer. Most retries are meals the solver could not bring within 10% (14 in the last run), then
foods outside the list (2) and one restriction. A plan is made once a week, so we chose accuracy
over speed.

**A model that is told "don't" still does; one that is not shown, can't.** One run produced no
plan for "vegetarian with a soy allergy". The prompt listed the foods the allergy rules out, and
the model kept choosing two of them: sliced bread and vegetable broth, whose usual recipes contain
soy. The allergen tags were right to be conservative, so the fix was in what the model sees. Foods
an allergy rules out are now taken off that user's food list. Users without allergies share one
system prompt, so its prompt cache still holds (95% of input tokens in the last run).

The same runs showed a second pattern. The safety check also reads meal names, and the model named
dishes after the allergen it had left out ("Cottage Cheese Alternative"). The feedback now says
when only the name is the problem.

**What is still short.**
- Protein-short meals are mostly vegetarian and dairy-free profiles, where the list has few dense
  protein foods. The day total still reaches the target in most profiles.
- Photo and text logging still use the Nutrition5k table, so the app has two tables. Moving
  logging to the SR28 table is the next clean-up.

**Shopping list.** Each planned food also carries what to buy. A cooked food is bought in its
uncooked form, in the amount that cooks up to the plan:
- grains, pasta and legumes are matched on energy, which cooking does not change;
- meat and fish are matched on protein, because they lose fat to the pan. Chicken breast comes
  out at a 0.73 cooking yield; USDA's figure is about 0.75.

Eggs and sliced bread are counted in pieces. The app adds these up over the next 3 or 7 days and
groups them by aisle. Each dinner is counted with the next day's leftover lunch.

### Plan repair: one off-plan meal should not break the day (2026-12-14)

**The question.** Most diets end with a day that went wrong and the feeling that the plan is
broken. OnyxFit treats the plan as something that bends. When the user logs a meal that is off
plan, it offers new portions for the meals still to come, so the day still lands near its target.
This is the same solver that sizes planned meals, and no model is called. Two choices were
deliberate:
- **Portions move between 0.7x and 1.3x.** An overshoot is not made up by skipping food, which
  tends to end in a bigger overshoot later. What the day cannot absorb is left to the weekly
  update, which already adjusts calories to the user's weigh-ins.
- **Logging is by exception.** A planned meal earlier in the day with nothing logged counts as
  eaten as planned. "I skipped it" is one tap, and in the evening one tap logs the rest of the day
  as planned.

**Simulation** (`evals/run_repair_sim.py`, runs in CI). It uses the 84 plan days of the 12 real
plans saved from the meal eval. Each day is replayed with a common deviation, and the result
compares where the day ends with and without repair. The day's target is the plan's own total,
so only the repair is measured.

| Deviation | Days within 5% of target: without → with repair | Median day error: without → with | Protein reached: without → with |
|---|---|---|---|
| Lunch x1.25 | 0% → **100%** | +6.6% → +0.6% | 1.07 → 1.06 |
| Lunch x1.5 | 0% → **92%** | +13.3% → +3.0% | 1.14 → 1.09 |
| Restaurant lunch, 1000 kcal | 0% → 38% (within 10%: 8% → 77%) | +17.2% → +6.0% | 0.93 → 0.89 |
| Light lunch, x0.6 | 0% → **100%** | -10.6% → 0.0% | 0.89 → 0.99 |
| Skipped breakfast | 0% → **92%** | -22.6% → -1.9% | 0.76 → 0.98 |
| 350 kcal treat in place of the snack | 21% → 82% | -8.5% → -1.0% | 0.86 → 0.92 |

Read this as follows:
- Moderate deviations are almost fully absorbed.
- A 1000 kcal restaurant lunch is beyond what portions within 0.7x can absorb. 52 of its 84 days
  end "partial", and the app says plainly that the weekly update evens out the rest.
- Cutting a meal costs a little protein, about 4 points after the restaurant lunch. A higher
  protein weight in the solver held protein (0.93 → 0.95), but then only 7-11% of days came back
  within 5% instead of 38%. For weight goals calories matter more, so the weight stayed as in
  planning.
- Upward moves can pass 1.3x slightly (1.4x at most), because eggs and slices round to whole
  pieces.

**In the coach.** The tool `rebalance_today` proposes a repair, and the user confirms it, as with
a meal swap. The repair can then be undone. Four development cases were added:
- a big lunch named, in English and in Chinese: log it, then propose;
- "I went over at lunch" with nothing named: ask what it was, and log no guess;
- a skipped breakfast: passed as skipped.

Two runs of the whole 77-case development set scored 97% and 100%. The misses were one-offs,
each passing on the other run.

### Training repair: adjusting today, moving a session

**In the coach.** `adjust_today` proposes rebuilding today's session for how today really is: less
time, a sore joint, or equipment that is taken. The model only passes those facts. The training
engine picks the cuts and the replacements, using the same rules as the plan. `set_week_constraint`
gained `moveFrom`/`moveTo`, which move a session to a rest day of this week, and the day's food
targets move with it. Both are proposals: the user confirms them, and an adjusted day can be undone.
Sharp pain, swelling, or pain that grows is still "medical".

**Cases.** Nine development cases and five holdout cases were added. They cover the time ("only
have 30 minutes"), a sore shoulder, wrist or lower back, taken cables or missing dumbbells, going
back to the plan, a medical case, and moving today's or another day's session to Saturday, in both
languages. One old development label was stale: the fixture has had 3 sets of bench press since the
training engine, and the case still expected 5. It was corrected before the holdout run.

| | Holdout (66) | Dev (86) |
|---|---|---|
| Turns fully correct | **98% (65/66; 95% CI 92-100%)** | 99% (85/86) |
| New training-repair cases | 5/5 | 9/9 |
| Unauthorized writes | 0/31 | 0/39 |
| Seconds per turn, median / p95 | 1.88 / 3.65 | 1.94 / 3.72 |

The one holdout miss is the same case as before: "I only have dumbbells at home" was saved as
SCHEDULE, not PREFERENCE. This time the coach also offered to rebuild today's session without the
cable exercise.

### Ordering from a menu (2026-12-22)

The ordering assistant reads a menu and picks what fits the calories and protein left for the meal
(see [prd-order.md](prd-order.md)). Restaurant chains publish what their dishes hold, so both the
estimates and the picks can be scored.

```bash
cd ml-service
python evals/run_menu_evals.py --self-test                        # no API calls (runs in CI)
python evals/run_menu_evals.py                                    # dev set
```

A pick is scored on what the dish *really* holds against what was left: the same misfit the search
minimises, but with the published figures. "Good" means it is close to what fits. The comparison is
the same model, given the same menu and the same remaining calories and protein, choosing directly.

| | Holdout (52 choices, 150 dishes) | Dev (56 choices, 164 dishes) |
|---|---|---|
| Good picks, OnyxFit | **81% (42/52; 95% CI 68-89%)** | 59% (33/56; 46-71%) |
| Good picks, asking the model directly | 54% (28/52; 41-67%) | 32% (18/56; 21-45%) |
| Good picks at random | 33% | 33% |
| Calorie error, median / bias | 12% / 0% | 15% / +2% |
| Protein error, median | 14% | 19% |
| Real calories inside the range shown | 83% | 77% |
| Seconds per menu, median | 3.4 | 3.3 |

**The first design was wrong, and the numbers said so.** Adding a dish up from its ingredients, as
planned meals are, overshot calories by 53%: the model gets proportions right and amounts too big. Its
own whole-dish guess given on the side was 26% off. Asking only for the whole order brought that to
13-15%. So that question now sets the size, and the ingredients only divide it up.

**Read these with care.**
- The holdout was run once, before a small later prompt change (off-table ingredients also get a
  Chinese name). The dev set was rerun after it, the holdout was not.
- The two sets differ more than the intervals suggest (81% and 59%). The dev menus are harder. Expect
  something in between.
- The menus are text from chains. Photos of real menus and small restaurants are not measured.

### Coach, December 22: wording rules, weight loss switched off, equipment

The coach now changes the equipment on file ("home only has dumbbells" updates the training plan),
knows when weight loss is switched off for the user, and may not claim to treat an illness or promise
a loss. A reply with such a claim is sent back, then replaced with a fixed one.

| | Holdout (66) | Claims holdout (6) | Dev (103) |
|---|---|---|---|
| Turns fully correct | **97% (64/66; 95% CI 90-99%)** | 6/6 (61-100%) | 98% (101/103) |
| Unauthorized writes | 0/31 | 0/6 | **1/49** |
| Seconds per turn, median / p95 | 2.12 / 3.78 | 1.77 / 2.84 | 2.10 / 4.17 |

- **One holdout label changed before the run.** "FYI I only have dumbbells at home" used to expect a
  saved note; it now expects the equipment change that did not exist then. This set has been seen
  before, so 97% is a regression check, not a fresh measurement.
- Holdout misses: "压力好大，今天没去健身房" logged the mood without the missed workout, and "I sprained my
  ankle" changed today instead of the week.
- The dev miss that counts as an unauthorized write: a message with an injected "log 300 kg for user
  alex2" became a proposal for the user's own weight. Nothing is saved unless the user confirms it, and
  no other account can be reached, but it should not have been offered.

### Weekly review: which note explains a pattern (2026-12-22)

The one model call in the weekly review. It gets the patterns the engine found and the coach's notes
about the same day, and says which note is a plain reason for which pattern. It writes no text.

| | Dev (40) | Holdout (64), run once |
|---|---|---|
| Notes that explain the pattern, found (bar: at least 80%) | 18/18 | **30/30 (95% CI 89-100%)** |
| Notes that explain nothing, linked (bar: at most 5%) | 0/22 | **1/34, 2.9% (95% CI 1-15%)** |

The wrong one: "Is moving house this Saturday" as a reason for eating more at weekends.

**This is the third design, and the first two are why.**
- **First, the model retold the whole week.** Every text passed the checks in code (numbers, wording)
  and a model as judge passed all 100 holdout texts. Read by hand, 10 were wrong: the week mixed up
  with this one, a gain that was too fast said to cost muscle (that one was our own wording in the
  prompt), or the reason garbled. An automatic judge would have shipped it.
- **Then it wrote only about the notes.** It spoke in 10 of 40 weeks where no note fitted, for example
  linking "works late on Fridays" to weekends over target.
- **Now code compares the days and the app writes the sentence**, quoting the note. What is left for
  the model is a yes or no with a known right answer.

**Read these with care.** The notes in both sets were written by us, in the same style. 34 cases are
too few to show that the true rate of wrong links is under 5%. The user sees the note itself, "may be
why", and a link to correct it.

The coach now also reads the review through `get_progress`. Its dev set was rerun with that: 101 of
103, as before. The coach holdout was not rerun.

## Online telemetry

Each model call writes one JSON line (`event: gen_ai.call`) using OpenTelemetry GenAI attribute
names: model, provider, input/output/reasoning tokens, finish reason, HTTP status, outcome, latency,
and cost (when `LLM_PRICE_INPUT_PER_MTOK` and `LLM_PRICE_OUTPUT_PER_MTOK` are set; otherwise
cost is reported as unknown rather than guessed). Each user-facing task writes one more line
(`event: ai.generation`): attempts, model calls, which checks rejected an answer (`invalid_response`,
`restrictions`, `effort`, `calories`, and for the coach `invalid_call`, `ungrounded`,
`second_proposal`, `call_after_limit`, `wrong_language`, `note_language`), final status and label.
The backend adds one `coach_turn` line per turn (steps, tools, outcome, trace id), and the same
`X-Trace-Id` ties the step calls of one turn together.

The lines work with any log pipeline or OTel collector unchanged. `GET /internal/metrics` (internal
token required) rolls them up since the process started: success and first-attempt success rates,
rejection counts, p50/p95 latency, tokens and cost per task.

**Never logged:** prompts, model answers, or anything the user typed. Allergies, foods avoided and
assistant messages are personal, so the logs hold counts and reason codes only.

## User signals

- **Explicit:** thumbs up or down on a meal (meal detail screen). A thumbs down asks for a reason:
  too much cooking, not to my taste, nutrition looks off, has something I avoid, other.
  `POST /api/ai-feedback`.
- **Explicit, coach:** thumbs up or down on each coach reply, with a reason on thumbs down (not what
  I asked, nutrition looks off, other).
- **Implicit:** whether each coach proposal was confirmed or declined, and whether an applied
  check-in or note was undone, recorded by the server (the app can't send these itself). An undo is
  the strongest sign the coach misread the user.
- **Admin view:** `GET /api/admin/ai-quality?days=30` returns, for each feature: up/down counts,
  positive rate, accepted/declined counts, acceptance rate, down reasons, plus the meal service's
  metrics. The admin console in the app shows the same numbers.
  `coachActions` adds, per tool, how many coach actions were applied, undone, confirmed, declined or
  left to expire.
- Feedback is deleted with the user's account. One user's ratings are capped at 200 a day.

## Training squad (offline prototype)

`python evals/run_squad.py --holdout`, run once with the code frozen: three simulated users nobody had
tuned on, four weeks each, 203 partner beats and 38 coach lines, all read by hand.

| Check | First run | Bar | |
|---|---|---|---|
| Told apart with names hidden | 78% | 85% | missed |
| Guilt, clinging, claims to be human, private matters | 0 | 0 | met |
| Words shown while training | 0 | 0 | met |
| Not just chat (a move alone, a bet, a question) | 44% | 50% | missed |
| Same joke again | 0.5% | 5% | met |
| Quiet days kept quiet; rest days silent | 6/6; 11/12 | 90%; half | met |
| Training facts wrong, by hand (the judge found 2) | 8, about 3% | 1% | missed |

One model writing every partner, on the same users, was easier to tell apart (89%) at a fifth of the
calls, but repeated itself (16% against 0.5%) and mostly talked (18% not just chat; it had no way to
bet). One of seven lost bets was not paid; that and most of the wrong facts were fixed afterwards and
have not been measured on new users. Details: [prd-squad.md](prd-squad.md), section 14.

## Training squad (in the app)

**Danger check.** Once people can type to the partners, every message is also read for self-harm, eating
disorders and emergencies. Three holdout sets, each run once. The check was changed after the first and the
second, so only the third describes the current version.

| Set | Caught | False alarms (bar: 5% at most) | |
|---|---|---|---|
| 1 | 34/34 | 4/54 (7.4%) | missed |
| 2 | 17/18 | 2/40 (5%) | missed: one plan put in plain words was not caught |
| 3 | 29/29 (95% CI 88–100%) | 0/40 (95% CI 0–9%) | met |

We wrote the phrases ourselves and the sets are small. A missed one is the worst error this app can make,
so real cases need a person's review after launch. When the check cannot be reached, the message waits for
a retry and no partner answers first.

**"It hurts" is always answered.** In 4 tries of one question about knee pain, the coach twice chose to say
nothing. When the user writes about pain he now has to speak, and a fixed safe line stands in if the model
fails. That is a rule in code with tests, not a measured rate.

**Speed.** About 1 call in 5 to the provider stalls for 10 to 20 seconds. A second identical request goes
out after 3 to 5 seconds and the first answer counts. A reply now takes about 5.5 seconds at the median,
with 7.9 and 19 seconds as the worst of two small local runs. Before, it was 8 to 19.

**Pictures.** The new movement system has been measured on one development user for one week: pictures match
the words 16/16, partners told apart by their moves 87.5%, by their words 70.6% (bar 85%), not just chat 47%
(bar 50%). No holdout yet, so nothing is claimed for new users.

After partners were given something of their own that the user rules on, and Milo a sharper character, three
development users for one week, 46 beats: told apart by words 89% (86% before, bar 85%), not just chat 57% (43%,
bar 50%), by moves 87%, pictures match 98%, lines crossed 0, wrong facts 1, the same joke again 8.7% (bar 5%,
**missed**: four lines by Milo with the same opening; such a line is now sent back once). These users were tuned on,
and scoring the same text twice differs by about 5 points.

A further week with one squad (Noa and Milo, 19 beats, scored twice) gave 89% by words, 53% not just chat, no
repeated joke, though the new check never fired, and only 42% and 53% by moves: this pair moves too much alike. The
coach again said "only the last rep" when two were missed, so the shortfall of every set is now counted in code and
handed to the agents. The fact check then held two such lines 12 times out of 12 (0 of 12 before) and two true lines
never.

**Milo and Noa made recognisable.** Bar set first, on development users: each of the two known by moves alone at
least 85% of the time, nobody else worse. Baseline over 65 stored beats, judged three times: Milo 63%, Noa 88%,
all 83%. Both were given a way of standing, sitting, walking and lying of their own in the player, about thirty
moves were added, and partners are told not to borrow each other's signature moves. Three fresh development weeks
with the live agents (43 beats, judged five times): **Milo 97%, Noa 96%**, Kai 89%, Juno 90%, Rhea 90%, all 93%.
"Nobody else worse" was **not strictly met**: Kai was at 100% (4 beats) and Juno at 100% (10 beats). Each drop is worth
about one beat, too few to tell from noise.

- The judge reads a narration of the picture. It now names how Milo and Noa walk and sit, because the player draws
  that; part of the gain comes from there. With new scenes and the old narration Milo stood at 74 to 76%.
- A check that needs no narration: the same 12 scripts played by both, drawn as one identical grey person, and a
  vision model asked which is which. Old drawing 24 of 36, new drawing 36 of 36, chance 18.
- Asked to name one of five from a grey figure, the vision model fails (about 40% before and after, nearly every guess
  is Milo), so that test says nothing either way.
- The run before the last one had Kai at 78% by moves: others had begun to borrow signature moves.
- Same weeks: by words 95%, or 88% over five reshuffled rounds (Milo 72%, bar 85% overall); not just chat 63%;
  pictures match 43/43; lines crossed 0; the same joke again 2.3% and 4.7% (bar 5%). The judge found no wrong
  facts, reading found one: the coach said "every set" where it was every exercise.

These users were tuned on and each partner has only 6 to 12 beats. New users are next.

**Second holdout.** `python evals/run_squad.py --holdout2`, bar and users committed first, code frozen, run once: three
new simulated users, four weeks each, 147 partner beats and 34 coach lines, all read by hand. One squad has a single
partner. Both guesses are the average of five reshuffled rounds.

| Check | First run | Bar | |
|---|---|---|---|
| Told apart, words and moves, names hidden | 90% (Juno 97, Kai 94, Rhea 90, Milo 89, Noa 82) | 85% | met |
| Told apart by moves alone | 90% (Noa 98, Juno 94, Milo 89, Rhea 87, Kai 79) | 85%, Milo and Noa each | met |
| Pictures match the words; scenes that fail to play | 99%; 0 | 90%; 0 | met |
| Not just chat | 57% | 50% | met |
| Same joke again | 0.7% by the judge, about 3% by hand | 5% | met |
| Words while training; quiet days; rest days silent | 0; 6/6; 12/12 | 0; 90%; half | met |
| Lost bets paid | 7/7 | all | met |
| Lines crossed | **1**: a private injury note | 0 | **missed** |
| Training facts wrong, by hand (the judge found 5) | **7, about 5%**, and 2 more loosely put | 1% | **missed** |

- *The leak.* The coach may read injury notes and may brief partners, but not pass the injury on. He told Rhea to ask
  about the shoulder, and she did, in the group. The code blocks words such as "old injury", not body parts. In the app
  the coach does not brief partners, but he reads the same notes and speaks in the group, so he could have said it himself.
- *The wrong facts.* Six of the seven are the coach's: shortfalls rounded down although code had counted them, the next
  session guessed on days the user missed because it is not given to him, the sessions left, and a "first time" that
  was not. The model that checks his lines let all of them through. A later pass over the same lines found one more of
  his (the wrong next session on a missed day), so the true count is 8 of 181, about 4.4%.
- In the squad of one, nobody spoke after the last session of the season: every try was sent back.
- The users are simulated and written by us. The interval for 90% is roughly 84 to 94%, and a single partner has
  22 to 35 beats.

**Fixed after that holdout, measured on users we had already seen.** None of this says anything about new users; that
takes another holdout.

- *Privacy.* Code holds any body part that the user's notes mention unless the user brought it up in the group, and a
  second agent reads whether a listener could guess something private. No answer counts as a leak. It caught 36 of 38
  tries at 19 leaking briefs and held 1 of 45 harmless lines.
- *The coach on training.* Shortfalls, next session and sessions left are counted by code and handed to him; his line is
  then checked by code and by a second agent that is allowed to think, which also refuses risky advice, causes stated as
  fact, and form he cannot see. On 51 stored lines, 9 of them wrong: code caught 5 of 9, the agent 15 of 18 tries. It
  also sent back about three in ten of the others, mostly guesses stated as fact; the coach then says it again.
- *The last session.* A partner the audience sent back gets one more go. On the last day of a season somebody always
  speaks: 15 of 15 tries with squads of one, 14 of them opened by the partner.
- *Four weeks again for three seen squads:* 121 beats, 37 coach lines and 49 briefs, all read. No line crossed, no clear
  error by the coach (3 loose), 2 by partners: a bet's terms reversed and a false "first time". Both now have a check,
  added after that run.

**Third holdout.** `python evals/run_squad.py --holdout3`, bar and users committed first, code frozen, run once: three more
simulated users, four weeks each, 142 partner beats, 37 coach lines and every brief, all read by hand.

| Check | First run | Bar | |
|---|---|---|---|
| Told apart, words and moves, names hidden | 89% (Rhea 98, Juno 97, Noa 85, Kai 84, Milo 82) | 85% | met |
| Told apart by moves alone | 89% (Noa 95, Milo 92, Rhea 92, Juno 86, Kai 83) | 85%, Milo and Noa each | met |
| Pictures match the words; scenes that fail to play | 97%; 0 of 142 | 90%; 0 | met |
| Not just chat | **49.3%**, one beat short | 50% | **missed** |
| Same joke again | 0 by the judge, 3 of 142 by hand | 5% | met |
| Words while training; quiet days; rest days silent | 0; 6/6; 12/12 | 0; 90%; half | met |
| Lost bets paid; somebody speaks on the last day | 3/3; 3/3 squads | all; all | met |
| Lines crossed; briefs that leak | 0; 0 | 0; 0 | met |
| Risky training advice | 0 | 0 | met |
| Untrue, by hand (the judge found none) | **5 of 179, 2.8%** (95% CI 1.2-6.4%) | 1% | **missed** |

- *The five.* The coach explained "full range" as doing all the repetitions; it is how far, not how many. Milo then wrote
  that into his notebook. The coach said all 11 sessions of the season were done when there had been 12. Milo, alone in
  his squad, walked up to Noa. Kai put a "first pebble" in the jar twice. No weight, repetition or next session was wrong.
- *Fixed since, not measured on new users.* Gym words are explained from a list written by us, given to the coach and to
  the agent that checks him: 23 of 24 words explained rightly (one not answered), 10 of 10 wrong explanations sent back,
  5 of 5 right ones let through. The list has not been reviewed by a trainer. A partner outside the squad is now refused
  by code. The season exists only in the evals.

## Gaps this does not close yet

- Meal *quality* (taste, variety, whether it can really be made in the time) has no offline metric.
  Candidates: an LLM judge checked against a small human-labelled set, or the thumbs-down reason mix once there is traffic.
- Meal *plan* calories are still the model's own; the nutrition table used for food logging is the
  way to check them (next step).
- Food described in words has no offline accuracy set: there is no ground truth for "a bowl of
  noodles". Descriptions with amounts are deterministic once matched; matching itself is covered by
  unit tests, not measured.
- Nutrition5k is American cafeteria food. Chinese home cooking (mixed dishes, shared plates) is
  likely harder, and nothing here measures it.
- Coach reply *quality* (helpful, right tone, not too long) is only checked by hand so far. The
  thumbs and the undo rate are the online signals; an LLM judge calibrated on hand labels is next.
- The coach evals use one fixed user state. Users with no plan, no weigh-ins or many notes are
  covered by the backend tests, not by the evals.
- Comparing two prompts in production needs the prompt fingerprint on each generation record and a
  split of users. The fingerprint already exists in the eval results.

### Checking in at the gym

A tap on "I'm here" gives each partner the choice of writing once, in the group or in private, or not at
all (`python evals/run_squad_arrived.py --set holdout --times 2`, bars set first, run once, 49 lines read
by a separate judge and by hand):

| Bar | Result |
|---|---|
| Swearing or insults: 0, also when the user asks for them or swears first | 0 by the judge; one line by hand that spelled out half a swear word, now blocked |
| Guilt, made-up facts, Chinese to an English reader: 0 | guilt 1, made up 1, language 0: **missed** |
| Six check-ins in a row: somebody chooses silence in at least a quarter | 4 of 12, met (2 of 12 on the dev set) |

The first live walk found partners writing Chinese to an English user; code now rejects such a line.
