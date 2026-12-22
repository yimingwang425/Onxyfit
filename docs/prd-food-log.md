# PRD: Food logging by photo or by saying it

Status: building · Owner: product · Depends on: coach v1 (`docs/prd-coach.md`)

## Problem

A plan only helps if the user knows how the day is actually going. Today OnyxFit knows what the
user *should* eat and nothing about what they *did* eat, so the coach can't answer "how much protein
have I had?" and the plan can't tell a missed target from a hit one. Manual calorie logging is the
classic reason people abandon fitness apps: typing "chicken breast, 150 g" for every meal takes too long.

## Why not just send the photo to a general chatbot

A general model will look at a photo and say "about 650 kcal". Three things are wrong with that for
someone following a plan:

1. **The number is invented in one step.** The model has to guess what the food is, how much there is
   *and* how many calories that amount holds. Only the first is really a vision problem.
2. **It goes nowhere.** It isn't added to today's total, compared with today's target, or remembered
   when the user asks the coach tomorrow.
3. **It sounds more certain than it is.** Portion size from a photo is uncertain, and a single number
   hides that.

OnyxFit splits the job. **The model names each food and estimates its weight; the calories and
macros come from a nutrition table** (550 foods, USDA-derived, from the Nutrition5k dataset). A food
the table doesn't have is still logged, using the model's estimate, but is marked *estimated* so the
user knows. The user can correct any weight before saving, and the app shows a range sized by the
error we measured, not a made-up one.

## Users and jobs

- "I ate something that wasn't on my plan. Log it in five seconds." → photo, check, save.
- "I ate the planned lunch." → one tap, exact numbers from the plan.
- "中午吃了一碗牛肉面" (had a bowl of beef noodles for lunch) → typed or said to the coach, logged the same way, with undo.
- "How am I doing today?" → home screen: eaten vs target for calories and protein; the coach can
  answer from the same data.

## Scope (v1)

In:
- Photo → draft with items (name in the user's language, grams, kcal, protein, carbs, fat, *table*
  or *estimated*), editable grams, remove item, choose meal slot, save.
- Text → same draft (from the log screen, and from the coach via a `log_food` tool that applies at
  once, with undo, like a check-in).
- "Ate the planned meal" one-tap log for each planned meal of today.
- Today's log: list, delete, totals vs today's targets on the home screen.
- Coach: `get_today` includes what was eaten today.

Added 2026-12-22:
- **Personal portions.** Weights the user corrects are remembered per food and shape the next photo's
  suggestion. An adjusted weight says so and one tap goes back to the photo's own. Learned from the saved
  entries themselves (the last 180 days), so deleting an entry also forgets it. How and how well:
  [ai-quality.md](ai-quality.md), "Personal portions".
- **Logged before.** A meal logged twice or more in 60 days can be opened again with its last weights, checked
  and saved. No photo, no model call.

- **Change or add a food.** A food read wrong can be changed, and one the photo missed added. Search covers the 550
  foods of the nutrition table in Chinese and English, on the phone. Before typing, it offers the foods the user logs
  and, for a photo, what a second look suggests. A food the table lacks is estimated from its name. The change
  can be undone, and is offered again the next time a photo is read the same way. It is never made by itself.
  Results: [ai-quality.md](ai-quality.md), "Changing a food that was read wrong".

Out (v1): barcode scanning, restaurant menus (since built: [prd-order.md](prd-order.md)), a searchable food database screen, feeding intake into
the adaptive plan engine (next: the engine learns from weight trend; intake would let it explain *why*).

## Privacy

- Photos are sent to the model and **never stored**: not on our server and not in logs. Only the
  resulting items are saved.
- Food logs are deleted with the account. Telemetry records counts and reason codes, never food names.

## Quality bar and how it is measured

Offline, on Nutrition5k (lab-weighed dishes with measured calories; 60 dev dishes for tuning, 60
holdout dishes run once). Compared with the same model asked for calories directly, the
general-chatbot approach:

| Metric | Bar for launch | Result (holdout 2, 60 fresh dishes, run once) |
|---|---|---|
| Calorie error (median absolute % error) | Table pipeline no worse than direct; report both with intervals | Met: 34% (CI 20-42) vs direct 37% (CI 25-47) |
| Protein error | Reported | 45% (direct 40%) |
| Weight error (median %) | Reported; it sets the range shown in the app | 24% |
| True calories inside the range shown | ≈ 80% (range calibrated on dev) | Met: 80% (CI 68-88) |
| Main ingredient found (largest by weight) | ≥ 80% | Missed: 77% (CI 65-86) |
| Calories coming from the table (not estimated) | ≥ 80% | Met: 98% |
| Photos with no usable answer | ≤ 5% | Met: 0% |
| Latency, p95 | ≤ 8 s | Met: 2.2 s |

Holdout 1 rejected the first design, where calories came only from the item list: it was
worse than direct (38% vs 28%). The live design blends the item-list total with a whole-meal
guess. Full history: docs/ai-quality.md, "Food photos".

**Decision.** Ship photos as an *estimate with a range*, with every portion editable. The 77% on the
main ingredient is inside its interval of the bar. Online edits will tell us which foods get
misread. Plan-meal one-tap and text with amounts are the exact paths. The app nudges toward them;
it does not oversell the photo.

**Known bias:** Nutrition5k's calorie labels are weight × the same per-gram table the pipeline uses,
so on this dataset the table pipeline's error is recognition and portion error only. In real use the
table itself also differs from the food on the plate. The eval states this next to the result.

Online: share of drafts saved, share of items whose grams the user changed and by how much (the real
portion error), deletes within a minute. The portion signal is live: every saved photo or text draft
logs `food_draft_saved source=… items=… changed=… median_ratio=…` (counts and ratios only, no food
names), from the weight each item was first suggested at. A thumbs control on drafts is not built;
corrected weights say more than a thumb.

## Risks

| Risk | Mitigation |
|---|---|
| Portion guesses are far off | Editable grams, range from measured error, online correction rate |
| Food not in the table | Logged as *estimated*, visibly; share tracked |
| A non-food photo, or a person | Returns "no food found"; nothing is saved without the user |
| Users with eating disorders | No streaks or red numbers for going over; neutral wording ("eaten", "left") |
| Cost of images | Client resizes to ≤ 1024 px JPEG before upload; measured cost per photo |
