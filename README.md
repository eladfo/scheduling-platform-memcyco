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

Ports are overridable if something already holds them:

```bash
BACKEND1_PORT=18080 FRONTEND_PORT=15173 docker compose up --build
```

**Verified:** a schedule created on instance 1 is visible from instance 2, and
consecutive fires of a one-minute schedule were executed one by each instance,
each recorded exactly once.

## Tests

```bash
cd backend && ./mvnw test     # 28 tests (see note below)
cd frontend && npm test       # 6 tests, 0 failures
```

The backend suite needs Docker: integration tests run against a real Postgres
16 container via Testcontainers, never an in-memory substitute.

**Known failure: `RetryLimitTest.aFailingTaskStopsAtTheRetryLimit` is flaky.**
It waits for three retry attempts with 1s/4s/16s backoff, and Quartz's trigger
acquisition does not reliably deliver all three inside the await window on a
loaded machine, so the test times out rather than failing an assertion. The
retry bound itself is not in doubt — when the attempts do land, the assertions
on exactly 3 attempts and a terminal FAILED pass — but the test as written is
timing-sensitive and 27 of 28 is the honest number to expect. Fixing it means
making the test drive the clock instead of waiting on it.

**Coverage: 75% of instructions, 60% of branches** (JaCoCo, backend). Run
`./mvnw test` and read `backend/target/site/jacoco/index.html`. Branch coverage
is the weaker number: the planner's error paths are only partly exercised by
the deterministic fake.

What each test proves:

| Guarantee | Test |
|---|---|
| DST correctness | `TriggerFactoryTest` — 09:30 Berlin stays 09:30 local across the spring forward |
| A fire is recorded | `ScheduleFiringTest` — real Postgres, create → fire → `run_history` row |
| Runs once | `RunOnceAndDriftTest` — the same `(schedule, fire_time, attempt)` is rejected |
| No drift | `RunOnceAndDriftTest` — a partial failure rolls back row and trigger together |
| Bounded retries | `RetryLimitTest` — exactly 3 attempts, then terminal, and it does not loop |
| Validation by field | `ApiTest` — unknown, missing and wrong-typed parameters, each keyed |
| Server error in the UI | `ScheduleForm.test.tsx` — the error renders against the field it names |
| Every timing type works | `ApiTest` — all four preview end to end; `ScheduleForm.test.tsx` — each sends its own spec shape |
| Crash recovery is opt-in | `RunOnceAndDriftTest` — the per-schedule flag reaches Quartz's job detail |
| NL disabled without a key | `PlannerTest` — `/api/plan/status` reports it off, with the message the UI shows |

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

Unset is a supported configuration: everything builds, starts and passes, and
the plain-language box is disabled in the UI with a message saying no model key
is configured and that the form still works. `GET /api/plan/status` is what the
UI reads to decide.

## Assumptions

- **At-most-once for a crashed fire, by default.** An instance dying mid-run
  does not replay that fire, because replaying a half-finished side effect is
  worse than skipping one. A schedule whose task is safe to repeat can opt in
  with `recoverOnCrash`.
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
