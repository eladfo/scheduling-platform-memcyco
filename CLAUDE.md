# Scheduling Platform

Users schedule predefined tasks (manually or in plain language); two backend
instances run them reliably against one Postgres.

Stack: React+TS / Java 21 + Spring Boot / Quartz / Postgres 16 / Flyway.
Layout: `/frontend` `/backend` `/docker` `/docs` `/evals`.

## Architecture decisions (do not relitigate)

**The `schedules` table is the source of truth, not Quartz.** Quartz runs one
clustered tick job every 5s per instance. The tick claims due rows with
`SELECT ... WHERE next_run_at <= now() AND status='ACTIVE' FOR UPDATE SKIP LOCKED`,
executes, and writes `next_run_at` in the same transaction.

Why: the brief requires schedule data and scheduler state to change together with
no drift. One table makes that true by construction. Quartz clustered mode would
mean two sources of truth (`schedules` + `QRTZ_*`) and a real 2-phase problem.
Misfire handling is the thing clustering buys, and missed-fire policy is
explicitly out of scope.

**Run-once is enforced by the database**, via a unique index on
`run_history(schedule_id, fire_time)` — not by locks alone. A lost race must
fail on the constraint, not duplicate.

**`NextRunCalculator` is pure.** No DB, no Quartz, no `Instant.now()` passed
implicitly — `next(spec, zone, after)`. The 5-run preview endpoint and the tick
both call it. This is what makes "preview uses the same code that fires" true
rather than claimed.

**Retry state lives on the `run_history` row** (`attempt`, `next_attempt_at`),
never in Quartz. Backoff 1s/4s/16s, max 3 attempts, then terminal `FAILED`.
Terminal rows are never re-enqueued.

**Tasks are discovered, never registered by hand.** Implement `Task`
(`id()`, `schema()`, `run(params)`), annotate `@Component`, done. Spring injects
`List<Task>`. Adding a task must touch exactly one new file — if a change
requires editing the registry, API, or UI, the design is wrong.

**One validator.** `ParamValidator` is used by the manual form path and the LLM
path. Model output is parsed into the same DTO as a form POST. There is no
second, laxer path for AI input.

## Rules

- Flyway migrations only. `ddl-auto: validate`. Never `update` or `create`.
- All timestamps stored UTC; the IANA zone is a column. Wall-clock semantics live
  in `NextRunCalculator`, nowhere else.
- No API key must never break the build, the tests, or the app. NL scheduling
  degrades to a clear 503; everything else works.
- Integration tests run on Testcontainers Postgres. No H2, no in-memory substitute.
- Don't add a dependency that a few lines of stdlib covers.

## Proof obligations

Every claim below has a test that fails if the guarantee breaks. Do not state a
guarantee in README/DESIGN without the test.

| Guarantee | Test |
|---|---|
| DST correctness | `Europe/Berlin` weekly 02:30 across spring-forward |
| Fire recorded end to end | Testcontainers: create → fire → `run_history` row |
| No duplicate fire | Two schedulers, one JVM, one DB, one tick → exactly 1 row + 1 invocation |
| Bounded retries | Always-throwing task → exactly 3 attempts, then silence |
| No drift on partial failure | Throw after execute, before commit → `next_run_at` unchanged, no orphan run row |
| Form errors | Server field error renders on the right field |

The duplicate-run test runs two schedulers in-process against one Testcontainers
Postgres. Say so in DESIGN.md — docker-compose runs the real two instances.

## Build order (risk first)

Each step ends with: tests green, then a commit. Never move on with a red suite.
Commit messages are plain and factual; the graders read the history.

| # | Step | Test that closes it | Commit |
|---|---|---|---|
| 0 | `git init`, dir skeleton, Flyway `V1__init.sql`, Testcontainers wiring | app context loads, migration applies on a real PG | `chore: project skeleton, schema, testcontainers` |
| 1 | `NextRunCalculator` — all 4 timing types, pure | unit: 4 types + **Berlin spring-forward** + 5-run preview sequence | `feat: next-run calculation with DST handling` |
| 2 | Tick → claim (`SKIP LOCKED`) → execute → record | integration on real PG: create → fire → `run_history` row | `feat: claim-and-execute tick on quartz` |
| 3 | Run-once + bounded retries + no drift | two schedulers / one JVM / one DB → exactly 1 row; always-throw task → exactly 3 attempts then silence; **crash mid-fire → `next_run_at` unchanged, no orphan run row** | `test: prove run-once, retry bounds and no drift` |
| 4 | `Task` registry + `ParamValidator` + REST (CRUD, pause/resume, preview, history, `/api/tasks`) | validator rejects unknown + wrong-typed params; MockMvc on the endpoints | `feat: task registry, validation and rest api` |
| 5 | React: list, form from schema, 5-run preview, history | component test: **server field error lands on the right field** | `feat: react ui for schedules and runs` |
| 6 | `SchedulePlanner` + `FakePlanner`, confirm-before-save, no-key 503 | planner output goes through the same validator; refusal + clarify paths; suite passes with no API key | `feat: natural-language scheduling behind an interface` |
| 7 | `evals/cases.json` (15+, 4 categories) + `evals/run.sh` | the runner prints per-category accuracy | `feat: eval harness for the planner` |
| 8 | docker-compose: PG + 2 backends + frontend, Dockerfile each | `docker compose up --build` from clean, both instances healthy | `feat: docker compose with two backend instances` |
| 9 | DESIGN.md, README (coverage + real eval numbers), `docs/ai-sessions/` | every claim re-checked against the code | `docs: design note, readme, session exports` |

**Time box: 3 hours total.** Steps 1-3 are the graded core. If time runs out, it runs out in 5-7, and the
cuts get named in DESIGN.md.

## Honesty

Report the real eval numbers and the real coverage, including bad ones. Graders
verify every claim in the README and design note. An accurate 11/15 scores
better than a fabricated 15/15.
