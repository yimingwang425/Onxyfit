# OnyxFit

**A trainer and nutritionist that keeps your plan working when life doesn't go to plan.**

OnyxFit tells you what to eat and how to train each day, in grams and kilograms. When you overeat, miss a session, have 25 minutes or a sore knee, it reworks the plan. Every week it uses your own measurements to say whether it is working.

Web: https://onyx-fit.app · English and Chinese · an Ionic/Angular app for Android and iPhone (the website is its product page), Spring Boot, Python LLM gateway

![Camera form check: set-up, live rep count, and the summary in Chinese and English](docs/img/form-check.png)

## Why not just ask a chatbot?

A general assistant can write a good plan. People still fail, because the plan breaks on contact with real life and nobody repairs it. OnyxFit is a stateful system that *runs* the plan:

| | General assistant | OnyxFit |
|---|---|---|
| Plan | Text in a chat | State: today's meals, loads, substitutions, history |
| Numbers | Written by the model | Computed from food tables, a solver and a training engine |
| Off-plan day | You ask again | Remaining meals or today's session are rebuilt, with undo |
| "Is it working?" | An opinion | Your measured energy expenditure, strength and waist trends |
| Next session | Another suggestion | Next load and reps from your logged sets |

If you like your assistant, keep it: OnyxFit is also an [MCP server](docs/mcp.md), so Claude or Cursor can read and update your plan under the same rules.

## The principle: the model drafts and understands, engines decide

Language models are good at understanding "I had beef noodles and only have half an hour", and unreliable at arithmetic. So each does its own job:

- **Meal plans.** The LLM picks dishes and foods from a USDA-based table; a solver sets the grams.
- **Food logging.** The LLM recognises a photo or sentence; the result is mostly table lookups, shown as an editable estimate with a range. Weights the user corrects shape the next photo's estimate, and a food read wrong can be changed or a missed one added.
- **Ordering.** The LLM reads the menu and sizes up each dish; a search picks what fits the rest of the day, with changes worth asking for ("half the rice").
- **Coach.** An agent with typed tools. Logs can be undone; plan changes are proposals the user confirms. Numbers in replies are checked against the data it read.
- **Training.** No LLM. A rule engine handles equipment, volume, double progression, deloads and sore joints.
- **Adaptation.** A Kalman filter over weigh-ins estimates real energy expenditure, and the calorie target moves only when the evidence beats the uncertainty. When weight moves slowly it tells eating more from burning less, instead of cutting calories for both.
- **Weekly review.** The engine says whether the plan works, whether a miss was in the eating or in the plan, and what pattern it sees ("Friday is the workout you miss most"). The user picks one thing to work on, and the next review opens with whether it was met. The LLM only picks which of the coach's notes explains a pattern. An opt-in Sunday reminder says it is ready, and nothing about the user's health.
- **Talk to the workout.** "60 for 8", "30 more seconds", "my knee hurts": understood by rules on the phone, read back, one tap to undo. Questions go to the coach.
- **Training squad.** One or two AI partners with their own characters train on the same plan, in a group chat with the coach. Each partner is its own agent: it decides whether to speak, bets, remembers, and writes small scenes that a director agent turns into animation. When they may write first (9:00 to 21:00, three times a week at most) is a rule in code, not theirs to decide.
- **Form check (beta).** Pose estimation runs on the device; video never leaves the phone.
- **Safety.** No data reaches the model without the user's consent, and everything but the AI features works without it. Weight loss is off for under-18s, pregnancy, a history of eating disorders and low body weight, whatever goal is set.

## How well does it work?

Offline results, with misses included. Method, intervals and history are in [docs/ai-quality.md](docs/ai-quality.md).

| What | Result |
|---|---|
| Coach turns fully correct, holdout set (seen before, so a regression check) | 97% (64/66; 95% CI 90–99%) |
| Unauthorised writes, holdout set | 0/31 |
| Planned meals within 10% of their calorie target | 99% (70/71), from 45% before the solver |
| Planned meals short on protein | 11% (8/71), from 35% |
| Photo calorie error, median, lab-weighed dishes | 34%, against 37% asking the model directly; the intervals overlap |
| Menu picks that fit the day, holdout set | 81% (42/52; 95% CI 68–89%), against 54% asking the model directly |
| Main ingredient found in a photo | 77%, **below our 80% bar** |
| Right food among 4 suggestions after a wrong reading, holdout dishes | 37% (39/105; 95% CI 28–47%), against 26% for a fixed list |
| Weight error after a user's corrections (simulated users, measured photo errors) | 20%, from 43% |
| Spoken phrases understood in a workout, unread test phrases (text, not recordings) | 96% (273/283; 95% CI 94–98%), against 84% for the language model |
| Spoken phrases that changed a record wrongly without asking | 1.4% (4/283; 95% CI 0.6–3.6%), **above our 1% bar**; 14% for the language model |
| Coach's note that explains a pattern found, holdout | 100% (30/30; 95% CI 89–100%); 3% of unrelated notes linked (1/34; 95% CI 1–15%) |
| Weekly review: weight really standing still, called "working" (simulated users) | 12–17% at weeks 3–4, about 8% at week 6. **The weak spot** |
| Squad chat: messages that mean danger, caught, third holdout set | 29/29 (95% CI 88–100%), 0/40 false alarms; **the first two sets missed the bar** |
| Squad partners told apart with names hidden, second holdout | 90% (bar 85%; the first version had 78%); **facts wrong in about 4% of lines and one private note let slip, both miss the bar**; both fixed since, not yet measured on new users |
| Calorie target, median distance from the one a perfect estimate would give, users who follow the plan (simulated, holdout) | 160 kcal at the start, 123 after 4 weeks, 73 after 8, 55 after 26. **A month is not enough**, and we don't claim it |
| Coach cost (v1 run) | About $0.34 per 1,000 messages |

These measure the system, not health outcomes: there is no user study yet, and the adaptation results come from simulated users.

## Architecture

```
 Ionic/Angular app ──JWT──▶ Spring Boot backend ──shared secret──▶ ml-service (Flask) ──▶ LLM
 (pose model on device)      │  plan, training and energy engines    prompts, validation,   (any OpenAI-
                             │  coach orchestration, confirm/undo    food tables, solver,    compatible API)
 Claude, Cursor ──MCP──────▶ │  billing entitlements                 telemetry
                             └─ PostgreSQL
```

| Folder | What |
|---|---|
| [`mobile/app`](mobile/app) | The app, and the product page in `site` |
| [`backend`](backend) | API, engines, coach, MCP server, billing |
| [`ml-service`](ml-service) | LLM gateway, food tables, solver, evals |
| [`docs`](docs) | Product and design documents |

## Run it locally

You need Java 21, Node 22, Python 3.12 and a key for DeepSeek or another OpenAI-compatible API. Use the same `ML_SERVICE_TOKEN` in the first two terminals.

```bash
cd ml-service && pip install -r requirements.txt && ML_SERVICE_TOKEN=dev LLM_API_KEY=your-key python app.py
```

```bash
cd backend && ML_SERVICE_TOKEN=dev SECRET=$(openssl rand -base64 64 | tr -d '\n') ./mvnw -Dskip.npm -Dskip.installnodenpm
```

```bash
cd mobile/app && npm ci && npm start
```

The development backend uses a local H2 database with a ready account, `user` / `user` (registering needs a mail server). Set `apiUrl` in `mobile/app/src/environments/environment.ts` to `http://localhost:8080/api`. Production settings and the phone packages are in [docs/deployment.md](docs/deployment.md), one server of your own in [`deploy`](deploy).

## Tests

CI runs all of these on every push, plus self-tests of the eval harness that make no model calls.

```bash
cd ml-service && pip install pytest && python -m pytest -q tests
```

```bash
cd backend && ./mvnw verify -Dskip.npm -Dskip.installnodenpm -Dmodernizer.skip=true -Djacoco.skip=true
```

```bash
cd mobile/app && npx ng test --watch=false --browsers=ChromeHeadlessCI
```

Evals against a real model are run by hand before a prompt or model change; see [docs/ai-quality.md](docs/ai-quality.md).

## Documents

| Document | Language |
|---|---|
| [Product strategy](docs/product-strategy.md): users, competitors, positioning, roadmap | Chinese |
| [Measuring the AI](docs/ai-quality.md): evals, telemetry, results, known gaps | English |
| [Coach PRD](docs/prd-coach.md) | Chinese |
| [Food logging PRD](docs/prd-food-log.md) | English |
| [Training squad PRD](docs/prd-squad.md) | Chinese |
| [The squad characters: looks, humour, how to keep them](docs/squad-characters.md) | Chinese |
| [Handover: decisions, state, what is left](docs/handoff.md) | Chinese |
| [Ordering PRD](docs/prd-order.md) · [Content rules, privacy and licences](docs/compliance.md) | Chinese |
| [Training engine](docs/training-engine.md) · [Energy model](docs/energy-model.md) · [Weekly review](docs/weekly-review.md) · [Form guidance and diet–training coupling](docs/form-and-coupling.md) | Chinese |
| [Subscription](docs/billing.md) · [MCP server](docs/mcp.md) · [Deployment](docs/deployment.md) | Chinese |

---

OnyxFit gives general fitness and nutrition information. It is not medical advice.
