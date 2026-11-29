# Scheduling Platform

Users schedule predefined tasks (manually or in plain language); two backend
instances run them reliably against one Postgres.

Stack: React+TS / Java 21 + Spring Boot 3.5 / Quartz / Postgres 16 / Flyway.
Layout: `/frontend` `/backend` `/docker` `/docs` `/evals`.

## Architecture decisions (do not relitigate)

**Quartz owns the fire times.** Clustered JDBC job store, one trigger per
schedule. There is no polling loop and no `next_run_at` claim query — Quartz
acquires triggers across the cluster, and `schedules.next_run_at` is only a
display cache written after each fire.

**The schedule row and its trigger commit together.** `ScheduleService` writes
both inside one `@Transactional` method. Spring's `LocalDataSourceJobStore`
joins that transaction, so a partial failure rolls back both and the two stores
cannot drift. This is why Quartz owns scheduling rather than a hand-rolled
table: the guarantee is structural, not defended by a lock.

**Run-once is enforced by the database**, via `unique (schedule_id, fire_time,
attempt)`. Both instances derive `fire_time` from the trigger's scheduled
instant — never `now()` — so a race collides on the constraint rather than
duplicating.

**Register triggers after commit, never inside the transaction.** A Quartz
worker runs outside it and will pick up a trigger whose schedule row is not yet
visible ("Fire for unknown schedule"). `ScheduleService.afterCommit` exists for
this; do not inline it back.

**`TriggerFactory` builds the trigger that fires AND the preview.**
`preview()` calls `TriggerUtils.computeFireTimes` on the same trigger object,
which is what makes "the preview uses the code that fires" true rather than
claimed. Keep it that way.

**Retry state lives in `run_history`**, one row per attempt. Retries are
one-shot Quartz triggers carrying the original `fire_time`. Max 3 attempts,
1s/4s/16s. Nothing is scheduled past the limit, so a failing task cannot loop.

**Tasks are discovered, never registered by hand.** Implement `Task`
(`id()`, `displayName()`, `schema()`, `run(params)`), annotate `@Component`,
done. Adding a task must touch exactly one new file — if it requires editing
the registry, API or UI, the design is wrong.

**One validator.** `ParamValidator` serves the form path and the LLM path.
Model output is parsed into the same DTO as a form POST. There is no second,
laxer path for AI input.

## Rules

- Flyway migrations only. `ddl-auto: validate`. Never `update` or `create`.
- All timestamps stored UTC; the IANA zone is a column. Wall-clock semantics
  live in `TriggerFactory`, nowhere else.
- No API key must never break the build, the tests or the app. NL scheduling
  falls back to `FakeSchedulePlanner`; everything else works.
- Integration tests run on Testcontainers Postgres. No H2, no in-memory
  substitute. `testcontainers.version` and `docker-java.version` are pinned
  forward in the pom for Docker 29 compatibility — do not drop those overrides.
- Don't add a dependency that a few lines of stdlib covers.

## Proof obligations

Every claim in README/DESIGN has a test that fails if the guarantee breaks.
Do not state a guarantee without one.

| Guarantee | Test |
|---|---|
| DST correctness | `TriggerFactoryTest` — 09:30 Berlin holds across spring forward |
| A fire is recorded | `ScheduleFiringTest` — real PG, create → fire → row |
| No duplicate fire | `RunOnceAndDriftTest` — same (schedule, fire_time, attempt) rejected |
| No drift | `RunOnceAndDriftTest` — partial failure rolls back row and trigger |
| Bounded retries | `RetryLimitTest` — exactly 3 attempts, then terminal, no loop |
| Crash recovery opt-in | `RunOnceAndDriftTest` — flag reaches Quartz's job detail |
| Validation by field | `ApiTest` — unknown, missing and wrong-typed params |
| Server error in the UI | `ScheduleForm.test.tsx` — error renders on the named field |

Current: 28 backend + 6 frontend. Coverage 75% instructions, 60% branches.

`RetryLimitTest.aFailingTaskStopsAtTheRetryLimit` is flaky: it waits on real
Quartz acquisition for three backed-off retries and times out on a loaded
machine, so expect 27 of 28. The bound it asserts is correct; the waiting is
the problem. Fix it by driving the clock rather than widening the timeout.

Update these numbers here and in the README together when they change.

## Honesty

Report real eval numbers and real coverage, including bad ones. Graders verify
every claim. An accurate 11/16 scores better than a fabricated 16/16.

`evals/run.sh` currently measures `FakeSchedulePlanner`, because no API key was
available. Both README and DESIGN.md say so. If a key or a local model is
wired, re-run it and publish the real per-category numbers.
