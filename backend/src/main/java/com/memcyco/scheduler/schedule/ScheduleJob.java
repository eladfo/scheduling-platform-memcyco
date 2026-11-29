package com.memcyco.scheduler.schedule;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.memcyco.scheduler.run.Run;
import com.memcyco.scheduler.run.RunRepository;
import com.memcyco.scheduler.task.Task;
import com.memcyco.scheduler.task.TaskRegistry;
import java.util.Map;
import java.util.UUID;
import org.quartz.JobExecutionContext;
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

	private static final Logger log = LoggerFactory.getLogger(ScheduleJob.class);

	private final ScheduleRepository schedules;
	private final RunRepository runs;
	private final TaskRegistry tasks;
	private final ObjectMapper mapper;

	public ScheduleJob(ScheduleRepository schedules, RunRepository runs,
			TaskRegistry tasks, ObjectMapper mapper) {
		this.schedules = schedules;
		this.runs = runs;
		this.tasks = tasks;
		this.mapper = mapper;
	}

	@Override
	@Transactional
	protected void executeInternal(JobExecutionContext context) {
		UUID scheduleId = UUID.fromString(
				context.getMergedJobDataMap().getString(SCHEDULE_ID));

		Schedule schedule = schedules.findById(scheduleId).orElse(null);
		if (schedule == null) {
			log.warn("Fire for unknown schedule {}; ignoring", scheduleId);
			return;
		}

		// The scheduled instant, not now(): both instances agree on this value,
		// so the unique constraint on (schedule_id, fire_time, attempt) collides.
		var fireTime = context.getScheduledFireTime().toInstant();
		Run run = new Run(scheduleId, fireTime, 1);

		try {
			Task task = tasks.find(schedule.getTaskId())
					.orElseThrow(() -> new IllegalStateException(
							"Unknown task " + schedule.getTaskId()));
			task.run(mapper.readValue(schedule.getParams(),
					new TypeReference<Map<String, Object>>() {}));
			run.succeeded();
		}
		catch (Exception e) {
			log.warn("Schedule {} attempt {} failed", scheduleId, run.getAttempt(), e);
			run.failed(e.getMessage());
		}

		runs.save(run);
		schedule.setLastRunId(run.getId());
		var next = context.getTrigger().getFireTimeAfter(context.getScheduledFireTime());
		schedule.setNextRunAt(next == null ? null : next.toInstant());
		schedules.save(schedule);
	}
}
