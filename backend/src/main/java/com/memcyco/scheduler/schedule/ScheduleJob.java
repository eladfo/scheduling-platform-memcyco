package com.memcyco.scheduler.schedule;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.memcyco.scheduler.run.Run;
import com.memcyco.scheduler.run.RunRepository;
import com.memcyco.scheduler.task.Task;
import com.memcyco.scheduler.task.TaskRegistry;
import java.util.Date;
import java.util.Map;
import java.util.UUID;
import org.quartz.JobBuilder;
import org.quartz.JobExecutionContext;
import org.quartz.Scheduler;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.TriggerBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.quartz.QuartzJobBean;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Runs one fire of one schedule.
 *
 * <p>The JobDataMap carries only the schedule id, so an edit takes effect from
 * the next run: parameters are loaded from the row at fire time, never captured
 * when the trigger was built.
 *
 * <p>The whole method is one transaction. Spring's LocalDataSourceJobStore
 * shares this transaction, so the run row and Quartz's trigger state commit
 * together: a failure after the task ran rolls both back rather than leaving
 * the two stores disagreeing.
 */
@Component
public class ScheduleJob extends QuartzJobBean {

	public static final String SCHEDULE_ID = "scheduleId";
	public static final String ATTEMPT = "attempt";
	public static final String FIRE_TIME = "fireTime";

	/** Bounded: attempt 1 plus two retries, then the fire is terminally failed. */
	public static final int MAX_ATTEMPTS = 3;

	private static final long[] BACKOFF_SECONDS = { 1, 4, 16 };

	private static final Logger log = LoggerFactory.getLogger(ScheduleJob.class);

	private final ScheduleRepository schedules;
	private final RunRepository runs;
	private final TaskRegistry tasks;
	private final ObjectMapper mapper;
	private final Scheduler scheduler;

	public ScheduleJob(ScheduleRepository schedules, RunRepository runs,
			TaskRegistry tasks, ObjectMapper mapper, Scheduler scheduler) {
		this.schedules = schedules;
		this.runs = runs;
		this.tasks = tasks;
		this.mapper = mapper;
		this.scheduler = scheduler;
	}

	@Override
	@Transactional
	protected void executeInternal(JobExecutionContext context) {
		var data = context.getMergedJobDataMap();
		UUID scheduleId = UUID.fromString(data.getString(SCHEDULE_ID));
		int attempt = data.containsKey(ATTEMPT) ? data.getInt(ATTEMPT) : 1;

		Schedule schedule = schedules.findById(scheduleId).orElse(null);
		if (schedule == null) {
			log.warn("Fire for unknown schedule {}; ignoring", scheduleId);
			return;
		}

		// The scheduled instant, not now(): both instances agree on this value,
		// so the unique constraint on (schedule_id, fire_time, attempt) collides.
		// A retry re-uses the ORIGINAL fire time, so (schedule, fire_time, attempt)
		// identifies the attempt and all attempts of one fire group together.
		var fireTime = data.containsKey(FIRE_TIME)
				? java.time.Instant.parse(data.getString(FIRE_TIME))
				: context.getScheduledFireTime().toInstant();
		Run run = new Run(scheduleId, fireTime, attempt);

		try {
			Task task = tasks.find(schedule.getTaskId())
					.orElseThrow(() -> new IllegalStateException(
							"Unknown task " + schedule.getTaskId()));
			task.run(mapper.readValue(schedule.getParams(),
					new TypeReference<Map<String, Object>>() {}));
			run.succeeded();
		}
		catch (Exception e) {
			log.warn("Schedule {} attempt {} of {} failed", scheduleId, attempt, MAX_ATTEMPTS, e);
			run.failed(e.getMessage());
			if (attempt < MAX_ATTEMPTS) {
				run.retrying(scheduleRetry(scheduleId, fireTime, attempt + 1));
			}
		}

		runs.save(run);
		schedule.setLastRunId(run.getId());
		var next = context.getTrigger().getFireTimeAfter(context.getScheduledFireTime());
		schedule.setNextRunAt(next == null ? null : next.toInstant());
		schedules.save(schedule);
	}

	/**
	 * Schedules one extra attempt as a one-shot trigger with backoff. It carries
	 * the original fire time and the next attempt number, and no trigger is
	 * created past MAX_ATTEMPTS, so a failing task cannot loop.
	 */
	private java.time.Instant scheduleRetry(UUID scheduleId, java.time.Instant fireTime,
			int nextAttempt) {
		var at = java.time.Instant.now()
				.plusSeconds(BACKOFF_SECONDS[Math.min(nextAttempt - 1, BACKOFF_SECONDS.length - 1)]);
		var job = JobBuilder.newJob(ScheduleJob.class)
				.withIdentity("retry-" + scheduleId + "-" + fireTime.toEpochMilli()
						+ "-" + nextAttempt, "retries")
				.usingJobData(SCHEDULE_ID, scheduleId.toString())
				.usingJobData(ATTEMPT, nextAttempt)
				.usingJobData(FIRE_TIME, fireTime.toString())
				.build();
		var trigger = TriggerBuilder.newTrigger()
				.withIdentity(job.getKey().getName(), "retries")
				.startAt(Date.from(at))
				.withSchedule(SimpleScheduleBuilder.simpleSchedule()
						.withMisfireHandlingInstructionFireNow())
				.build();
		try {
			scheduler.scheduleJob(job, trigger);
		}
		catch (org.quartz.SchedulerException e) {
			throw new IllegalStateException("Could not schedule retry", e);
		}
		return at;
	}
}
