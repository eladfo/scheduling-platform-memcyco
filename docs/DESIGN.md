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

**If an instance dies mid-run**, the job's transaction never commits: no
`run_history` row, no advanced trigger state. Quartz's cluster check-in (5s)
recovers the trigger on the surviving instance.

Whether the interrupted fire is *replayed* is per-schedule, via
`recover_on_crash`. It defaults to false — at-most-once, the next scheduled
fire happens normally — because replaying a half-finished side effect is worse
than skipping one. A schedule whose task is safe to repeat opts in, and the
flag is passed to Quartz as `requestRecovery`, proven in
`RunOnceAndDriftTest`.

**No drift** comes from `LocalDataSourceJobStore`, which joins the Spring
transaction. The schedule row and its trigger are written in one commit, so a
partial failure rolls back both. `RunOnceAndDriftTest` proves it by failing
trigger construction after the row is written and asserting the row is gone.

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

**Cost and timeout.** 10s HTTP timeout, 512 max output tokens. No key means
`FakeSchedulePlanner`, so the build, the app and all tests work without one.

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
