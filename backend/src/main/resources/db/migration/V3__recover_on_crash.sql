-- Whether a fire interrupted by an instance crash is replayed on another
-- instance. Default false preserves the existing at-most-once behaviour:
-- replaying a half-finished side effect is worse than skipping one, so this
-- is opt-in per schedule.
alter table schedules
    add column recover_on_crash boolean not null default false;
