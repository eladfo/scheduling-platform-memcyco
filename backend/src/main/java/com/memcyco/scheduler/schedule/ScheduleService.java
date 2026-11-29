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
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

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

		// Quartz workers run outside this transaction. Registering the job before
		// commit lets a worker pick up the trigger and find no schedule row, so
		// the trigger is only created once the row is durably visible.
		afterCommit(() -> scheduler.scheduleJob(jobFor(saved), trigger));
		// getNextFireTime() is only populated once Quartz schedules the trigger,
		// which now happens after commit, so compute the first fire directly.
		saved.setNextRunAt(firstFireOf(trigger));
		return repository.save(saved);
	}

	/** An edit replaces the trigger; the next fire uses the new timing and params. */
	@Transactional
	public Schedule update(Schedule schedule, TimingSpec spec) throws SchedulerException {
		Schedule saved = repository.save(schedule);
		Trigger trigger = triggers.build(saved.getId(), spec, saved.getZone());
		scheduler.rescheduleJob(triggers.keyFor(saved.getId()), trigger);
		saved.setNextRunAt(firstFireOf(trigger));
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

	private JobDetail jobFor(Schedule schedule) {
		return JobBuilder.newJob(ScheduleJob.class)
				.withIdentity(jobKey(schedule.getId()))
				.usingJobData(ScheduleJob.SCHEDULE_ID, schedule.getId().toString())
				// Quartz replays this fire on another instance after a crash only
				// when the schedule opted in; otherwise the fire is skipped.
				.requestRecovery(schedule.isRecoverOnCrash())
				.build();
	}

	private java.time.Instant firstFireOf(Trigger trigger) {
		var at = ((org.quartz.spi.OperableTrigger) trigger).computeFirstFireTime(null);
		return at == null ? null : at.toInstant();
	}

	/** Runs after the current transaction commits, or immediately if there is none. */
	private void afterCommit(SchedulerAction action) throws SchedulerException {
		if (!TransactionSynchronizationManager.isSynchronizationActive()) {
			action.run();
			return;
		}
		TransactionSynchronizationManager.registerSynchronization(
				new TransactionSynchronization() {
					@Override public void afterCommit() {
						try {
							action.run();
						}
						catch (SchedulerException e) {
							throw new IllegalStateException("Could not register trigger", e);
						}
					}
				});
	}

	@FunctionalInterface
	private interface SchedulerAction {
		void run() throws SchedulerException;
	}
}
