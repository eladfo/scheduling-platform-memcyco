# Design note

## Architecture

```
React (vite, nginx)
  -> REST  /api/tasks  /api/preview  /api/schedules  /api/plan
       -> ScheduleService ──┐ one transaction
       -> ParamValidator    ├─ schedules row   (Postgres)
       -> TriggerFactory  ──┘  QRTZ_* trigger  (Postgres, clustered)
                                    |
                            Quartz fires ScheduleJob
                                    |
                     load row -> run task -> run_history
```

**One fire, end to end.** Quartz's clustered JDBC job store acquires the
trigger on one instance. `ScheduleJob` reads `scheduleId` from the JobDataMap —
the only thing it carries — loads the schedule row, resolves the task from
`TaskRegistry`, runs it with the parameters as they are *now*, and writes a
`run_history` row. The run's `fire_time` is the trigger's scheduled instant,
never `now()`.

## Delivery semantics

**Runs once** means: at most one `run_history` row per
`(schedule_id, fire_time, attempt)`, enforced by the `uq_run_fire` unique
constraint. Quartz clustering already prevents two instances acquiring the same
trigger; the constraint is the backstop that makes the guarantee a property of
the database rather than of the scheduler's correctness. Both instances derive
the same `fire_time` from the trigger, so a race collides rather than
duplicates.

**If an instance dies mid-run**, the job's own transaction never commits, so
there is no `run_history` row for that attempt. Quartz's trigger state is a
separate matter: Quartz commits the acquisition — advancing the trigger and
writing the fired-trigger entry — *before* the job body runs, so that fire is
not re-offered by itself. What recovers is the instance: after the cluster
check-in interval (5s) another node reclaims the dead instance's entries.

Whether the interrupted fire is *replayed* is per-schedule, via
`recover_on_crash`. It defaults to false — at-most-once, the next scheduled
fire happens normally — because replaying a half-finished side effect is worse
than skipping one. A schedule whose task is safe to repeat opts in, and the
flag is passed to Quartz as `requestRecovery`, proven in
`RunOnceAndDriftTest`.

**No drift, and its exact limit.** The job store is
`LocalDataSourceJobStore` on the application's own `DataSource`, so Quartz
reads and writes trigger state through the shared transaction.

Trigger *registration*, however, runs `afterCommit` — deliberately outside the
transaction. Registering inside it let a Quartz worker on another connection
acquire the trigger before the schedule row was visible ("Fire for unknown
schedule"). The cost of that choice:

- A failure in **trigger construction**, before commit, rolls back the row.
  This is what `RunOnceAndDriftTest` proves, and it is the only case proven.
- A failure in **`scheduleJob` itself**, after commit, leaves a committed
  schedule row with no trigger. The schedule is then inert — it never fires,
  rather than firing unrecorded — but this is not atomic and is not tested.

So "the row and the trigger change together" holds for the pre-commit path
only. The registration-failure window is a real gap, not a guarantee.

## Time

All instants are stored UTC; the IANA zone is a column.

| Timing | Behaviour across DST |
|---|---|
| `WEEKLY` | Wall-clock. 09:30 stays 09:30 local, so the UTC instant shifts by an hour. |
| `CRON` | Wall-clock, same mechanism — the zone is set on the `CronExpression`. |
| `INTERVAL` | Absolute duration. "Every 2 hours" stays 2 hours of real time and does not re-anchor. |
| `ONE_TIME` | A single absolute instant. |

The 5-run preview is computed by `TriggerUtils.computeFireTimes` on the trigger
built by `TriggerFactory` — the same object that fires — so the preview cannot
drift from reality.

## AI

**Contract.** The planner returns exactly one of `Proposed`, `Clarify`,
`Refuse`. There is no fourth case, so "I could not do this" cannot degrade into
a wrong schedule. The model is asked for JSON; anything unparseable or
unrecognised becomes `Refuse`.

**Validation.** A `Proposed` goes through the same `TaskRegistry` lookup, the
same `ParamValidator` and the same `TimingSpecs.parse` as a hand-filled form,
*before* the user sees it. There is no separate, laxer path for model output.
Planning saves nothing; the user confirms by POSTing the proposal to
`/api/schedules`, which validates it a second time.

**Cost and timeout.** 10s HTTP timeout, 512 max output tokens.

**Without a key the feature is off, not silently degraded.**
`GET /api/plan/status` reports `modelConfigured: false` and the UI disables the
plain-language input with a message saying so. `FakeSchedulePlanner` is used
only by the tests and by `evals/run.sh`; it is never presented to a user as a
model.

**What the evaluation showed.** `evals/run.sh` reports accuracy per category
over 16 cases. **The committed numbers are for the deterministic fake, not a
model** — we did not have a key during the time box, and reporting a fake's
score as a model's would be dishonest. The harness is real and one command
reports against whichever planner the backend has.

**Where it still fails.** The fake only recognises the shapes it was written
for; it clarifies on anything else. Against a real model we would expect the
injection and unsupported categories to be weakest, since both depend on the
model choosing to refuse rather than to be helpful.

## Cuts

Two kinds of absence, kept separate on purpose.

**No test with two live schedulers.** Run-once is proven by the unique
constraint in `RunOnceAndDriftTest` and by a manual two-instance Compose run
(a schedule created on instance 1 was visible from instance 2, and consecutive
fires were executed one by each instance). An automated test that starts a
second clustered scheduler against the same database is the missing piece.

**Decided against, within this scope.** Overlap and misfire policies, metrics,
auth, pagination and live updates are out of scope per the brief. The one with
real design weight is the overlap policy: a long task can still overlap its own
next fire, and choosing between skip, queue and allow is a product decision we
would want to make deliberately rather than default.

**Not reached, for time or resources.** A real evaluation run: no API key was
available inside the time box, so `evals/run.sh` measures the deterministic
fake. The harness is real and one command runs it against whichever planner the
backend has, but the numbers in this repo are not a model's. This is the
biggest honesty gap in the submission.

First three things next:
1. **A real eval run against Claude**, with the numbers published here.
2. **An overlap policy** (skip / queue / allow), the first thing a long-running
   task will need.
3. **Per-task retry and backoff settings**, which are global constants today
   (3 attempts, 1s/4s/16s) rather than a property of the task or schedule.

## Scale

At 100,000 schedules and 2,000 fires/minute, **Quartz's trigger acquisition is
what breaks first.** Every instance polls `QRTZ_TRIGGERS` with a cluster-wide
lock; that lock serialises acquisition across the cluster and becomes the
ceiling well before Postgres runs out of capacity.

What changes: raise `batchTriggerAcquisitionMaxCount` to amortise the lock,
partition schedules across several Quartz scheduler instances by key so each
has its own lock, and move `run_history` to a partitioned table with a
retention policy — at 2,000 fires/minute it grows by ~1M rows a day and the
per-schedule history query degrades first.

Task execution should also leave the Quartz worker thread: today a slow task
occupies a scheduler thread, so one slow task class can starve the pool.

## Working with Claude Code

**Delegated:** boilerplate with a clear shape — entity and DTO definitions, the
REST controller, the React components, the Dockerfiles, the eval case list.

**Reviewed by hand:** everything touching the guarantees. The transaction
boundaries in `ScheduleService`, the retry bound, the unique constraint, and
every test assertion — a test that passes for the wrong reason is worse than no
test.

**Where it was wrong.** Three, all caught by tests rather than by reading:

1. **Day-of-week mapping.** The first `TriggerFactory` emitted `8` for Sunday —
   `java.time` is MON=1..SUN=7, Quartz cron is SUN=1..SAT=7. The DST test caught
   it immediately.
2. **A fire-before-commit race.** Trigger registration sat inside the creating
   transaction, so a fast-firing schedule could be picked up by a Quartz worker
   before its row was visible: "Fire for unknown schedule". The step 2 test had
   masked it because an interval trigger's first fire happened to land after the
   commit; the one-time trigger in the retry test exposed it. Fixed by deferring
   registration to `afterCommit`.
3. **An architecture argument made on a wrong premise.** It argued against
   Quartz owning the fire times on the grounds that the job store could not join
   a Spring transaction. `LocalDataSourceJobStore` does exactly that. The
   reviewer caught it, and the design changed as a result — this document
   describes the design that argument would have prevented.

A fourth, caught by running rather than testing: `docker compose up` was
written and committed before it was ever executed. It turned out the stack came
up fine, but the claim was in the README a commit before anyone had checked it.
