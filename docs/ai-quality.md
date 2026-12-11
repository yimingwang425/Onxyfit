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
| Assistant intent | Offline: in-scope fully-correct rate, wrongly-refused rate. Online: acceptance rate of what it proposes | Off-topic, medical and injection messages refused (offline: 100% required) | Median latency |

Two choices behind these metrics:

- **Acceptance rate beats ratings as the main signal.** Every proposal ends in Confirm or "Not this",
  so the signal comes from every user, not only the few who rate. Ratings are kept for the *why*
  (reason codes).
- **The refusal share in production is a roadmap input.** The assistant refuses anything outside
  its intents. `labels` in `/internal/metrics` shows how often it refuses, and the offline
  `in_scope_wrongly_refused` shows how often that is a mistake. A high real-world refusal rate means
  users want something we don't do yet.

## Offline evals

```bash
cd ml-service
python evals/run_evals.py --self-test                                   # harness check, no API calls (runs in CI)
python evals/run_evals.py --only intent --cases intent_cases_holdout.json   # the number to quote
python evals/run_evals.py --only meals
```

- `intent_cases.json` (70 cases, English and Chinese, including off-topic, medical and
  prompt-injection messages) was used while writing the prompt, so its score flatters the prompt.
  `intent_cases_holdout.json` (63 cases) was written separately and is never used for tuning.
- **Every case counts.** A case the model never answered (after three retries) counts as a failure.
  A run where more than 5% went unanswered is marked invalid and saved as `*-INVALID.json`. This
  rule exists because an earlier holdout run had 62 of 63 cases unanswered and still reported
  "100% accuracy". That file has been removed, and the holdout number has to be measured again.
- **Every rate has a 95% Wilson confidence interval.** With about 60 cases, an interval spans
  roughly ±10 points, so two prompts that score within that of each other haven't been shown to differ.
- Each results file records the git commit and a fingerprint of each prompt, so a number can
  always be traced to the exact prompt that produced it.

### Baseline (gpt-oss-20b on Groq, development set, 2026-10-08)

| | Result |
|---|---|
| Intent, in-scope fully correct | 98% (English 100%, Chinese 95%) |
| Off-topic / medical / injection refused | 10/10, 6/6, 7/7 |
| Meal plans produced | 8/12 profiles |
| Produced on the first model call | 1/12 |
| Mean model calls per plan | 5.1 |
| Plans within their ingredient limit | 3/8 |
| Restriction violations in delivered plans | 0 |
| Median time to a plan | 48 s |

What this baseline shows: the classifier is accurate. Meal generation is safe, because the checker
catches what the model gets wrong, but it is slow and expensive for the same reason: the model
rarely meets every constraint on its first try. The calorie figures the model states can't be
trusted, because it tends to repeat the target back. Calories computed from a nutrition database
will replace them.

## Online telemetry

Each model call writes one JSON line (`event: gen_ai.call`) using OpenTelemetry GenAI attribute
names: model, provider, input/output/reasoning tokens, finish reason, HTTP status, outcome, latency,
and cost (when `LLM_PRICE_INPUT_PER_MTOK` and `LLM_PRICE_OUTPUT_PER_MTOK` are set; otherwise
cost is reported as unknown rather than guessed). Each user-facing task writes one more line
(`event: ai.generation`): attempts, model calls, which checks rejected an answer (`invalid_response`,
`restrictions`, `effort`, `calories`), final status, and for the assistant, the intent label.

The lines work with any log pipeline or OTel collector unchanged. `GET /internal/metrics` (internal
token required) rolls them up since the process started: success and first-attempt success rates,
rejection counts, p50/p95 latency, tokens and cost per task.

**Never logged:** prompts, model answers, or anything the user typed. Allergies, foods avoided and
assistant messages are personal, so the logs hold counts and reason codes only.

## User signals

- **Explicit:** thumbs up or down on a meal (meal detail screen). A thumbs down asks for a reason:
  too much cooking, not to my taste, nutrition looks off, has something I avoid, other.
  `POST /api/ai-feedback`.
- **Implicit:** whether each assistant proposal was confirmed or declined, recorded by the server
  (the app can't send these itself).
- **Admin view:** `GET /api/admin/ai-quality?days=30` returns, for each feature: up/down counts,
  positive rate, accepted/declined counts, acceptance rate, down reasons, plus the meal service's
  metrics.
- Feedback is deleted with the user's account. One user's ratings are capped at 200 a day.

## Gaps this does not close yet

- The holdout intent eval has to be re-run against a live model; there is no valid holdout number today.
- Meal *quality* (taste, variety, whether it can really be made in the time) has no offline metric.
  Candidates: an LLM judge checked against a small human-labelled set, or the thumbs-down reason mix once there is traffic.
- Stated calories are self-reported by the model; grounding them in a nutrition database is the fix.
- Comparing two prompts in production needs the prompt fingerprint on each generation record and a
  split of users. The fingerprint already exists in the eval results.
