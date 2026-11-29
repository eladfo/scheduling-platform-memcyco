package com.memcyco.scheduler.schedule;

import com.memcyco.scheduler.timing.TimingSpec;
import com.memcyco.scheduler.timing.TriggerFactory;
import java.util.UUID;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;
import org.quartz.Trigger;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Writes the schedule row and its Quartz trigger in one transaction.
 * LocalDataSourceJobStore shares the Spring transaction, so the two cannot
 * drift: either both land or neither does.
 */
@Service
public class ScheduleService {

	private final ScheduleRepository repository;
	private final Scheduler scheduler;
	private final TriggerFactory triggers;

	public ScheduleService(ScheduleRepository repository, Scheduler scheduler,
			TriggerFactory triggers) {
		this.repository = repository;
		this.scheduler = scheduler;
		this.triggers = triggers;
	}

	@Transactional
	public Schedule create(Schedule schedule, TimingSpec spec) throws SchedulerException {
		Schedule saved = repository.save(schedule);
		Trigger trigger = triggers.build(saved.getId(), spec, saved.getZone());

		scheduler.scheduleJob(jobFor(saved.getId()), trigger);
		saved.setNextRunAt(trigger.getNextFireTime() == null
				? null : trigger.getNextFireTime().toInstant());
		return repository.save(saved);
	}

	/** An edit replaces the trigger; the next fire uses the new timing and params. */
	@Transactional
	public Schedule update(Schedule schedule, TimingSpec spec) throws SchedulerException {
		Schedule saved = repository.save(schedule);
		Trigger trigger = triggers.build(saved.getId(), spec, saved.getZone());
		scheduler.rescheduleJob(triggers.keyFor(saved.getId()), trigger);
		saved.setNextRunAt(trigger.getNextFireTime() == null
				? null : trigger.getNextFireTime().toInstant());
		return repository.save(saved);
	}

	@Transactional
	public void pause(UUID id) throws SchedulerException {
		scheduler.pauseTrigger(triggers.keyFor(id));
		repository.findById(id).ifPresent(s -> s.setStatus(Schedule.Status.PAUSED));
	}

	@Transactional
	public void resume(UUID id) throws SchedulerException {
		scheduler.resumeTrigger(triggers.keyFor(id));
		repository.findById(id).ifPresent(s -> s.setStatus(Schedule.Status.ACTIVE));
	}

	@Transactional
	public void delete(UUID id) throws SchedulerException {
		scheduler.deleteJob(jobKey(id));
		repository.deleteById(id);
	}

	private JobKey jobKey(UUID id) {
		return JobKey.jobKey(id.toString(), TriggerFactory.JOB_GROUP);
	}

	private JobDetail jobFor(UUID id) {
		return JobBuilder.newJob(ScheduleJob.class)
				.withIdentity(jobKey(id))
				.usingJobData(ScheduleJob.SCHEDULE_ID, id.toString())
				.requestRecovery(false)
				.build();
	}
}
