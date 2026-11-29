# Scheduling Platform

Users schedule predefined tasks, in a form or in plain language, and two
backend instances run them reliably against one Postgres.

Read [docs/DESIGN.md](docs/DESIGN.md) first.

## Run it

```bash
cd docker
docker compose up --build
```

- UI: http://localhost:5173
- Backends: http://localhost:8080 and http://localhost:8081 (two instances, one database)

## Tests

```bash
cd backend && ./mvnw test     # 24 tests, 0 failures, 0 skipped
cd frontend && npm test       # 3 tests
```

The backend suite needs Docker: integration tests run against a real Postgres
16 container via Testcontainers, never an in-memory substitute.

**Coverage is not measured.** We did not wire JaCoCo inside the time box, so no
coverage number is claimed here rather than an invented one. What is claimed is
the test count above and what each test proves:

| Guarantee | Test |
|---|---|
| DST correctness | `TriggerFactoryTest` — 09:30 Berlin stays 09:30 local across the spring forward |
| A fire is recorded | `ScheduleFiringTest` — real Postgres, create → fire → `run_history` row |
| Runs once | `RunOnceAndDriftTest` — the same `(schedule, fire_time, attempt)` is rejected |
| No drift | `RunOnceAndDriftTest` — a partial failure rolls back row and trigger together |
| Bounded retries | `RetryLimitTest` — exactly 3 attempts, then terminal, and it does not loop |
| Validation by field | `ApiTest` — unknown, missing and wrong-typed parameters, each keyed |
| Server error in the UI | `ScheduleForm.test.tsx` — the error renders against the field it names |

## The evaluation set

```bash
./evals/run.sh          # needs the backend running
```

16 cases across clear, ambiguous, unsupported and injection; it prints accuracy
per category.

**Without a key this measures the deterministic fake, not a model.** No real
model run is reported here — see the AI section of the design note.

## The model key

```bash
SCHEDULER_LLM_API_KEY=sk-... docker compose up --build
```

Unset is a supported configuration: the deterministic planner is used instead,
everything builds, starts and passes, and plain-language scheduling returns a
clear message rather than failing.

## Assumptions

- **At-most-once for a crashed fire.** An instance dying mid-run does not replay
  that fire. Replaying a half-finished side effect is worse than skipping one.
- **Missed fires are not caught up.** Out of scope per the brief, so triggers
  use `withMisfireHandlingInstructionDoNothing`.
- **Tasks are trusted code**, not user input. They are classpath components, so
  adding one is a deploy, not an API call.
- **One task run per fire, no overlap policy.** A long task can overlap its own
  next fire; this is named as the first thing to build next.
- **Quartz `idleWaitTime` is 2s**, not the 30s default, so a 1s retry backoff is
  not delayed by up to 30s.

## Layout

```
backend/   Spring Boot 3.5, Java 21, Quartz, Flyway
frontend/  React 18, TypeScript, Vite
docker/    compose: one Postgres, two backends, the UI
docs/      DESIGN.md and the Claude Code sessions
evals/     the planner evaluation set and its runner
```
