-- Schedules are the single source of truth for what runs and when.
-- Quartz holds only the tick trigger (see V2); it never owns schedule state.

create table schedules (
    id              uuid primary key,
    name            text        not null,
    task_id         text        not null,     -- matches Task.id() in code; no FK by design
    params          jsonb       not null default '{}'::jsonb,
    timing_type     text        not null check (timing_type in ('ONE_TIME','INTERVAL','WEEKLY','CRON')),
    timing_spec     jsonb       not null,
    timezone        text        not null,     -- IANA zone id
    status          text        not null check (status in ('ACTIVE','PAUSED','COMPLETED')),
    next_run_at     timestamptz,              -- null = nothing further to run
    last_run_id     uuid,
    created_at      timestamptz not null default now(),
    updated_at      timestamptz not null default now(),
    version         bigint      not null default 0
);

-- The claim query's index: WHERE status = 'ACTIVE' AND next_run_at <= now()
create index idx_schedules_due on schedules (status, next_run_at);

create table run_history (
    id              uuid primary key,
    schedule_id     uuid        not null references schedules (id) on delete cascade,
    fire_time       timestamptz not null,     -- the SCHEDULED instant, never now()
    started_at      timestamptz,
    ended_at        timestamptz,
    status          text        not null check (status in ('RUNNING','SUCCEEDED','FAILED','RETRYING')),
    attempt         int         not null default 1,
    error           text,
    next_attempt_at timestamptz,
    -- The run-once guarantee. Two instances racing the same fire collide here.
    constraint uq_run_fire unique (schedule_id, fire_time, attempt)
);

create index idx_run_history_schedule on run_history (schedule_id, fire_time desc);
create index idx_run_history_retry on run_history (status, next_attempt_at);
