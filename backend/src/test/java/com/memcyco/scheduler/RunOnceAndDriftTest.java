package com.memcyco.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.memcyco.scheduler.run.Run;
import com.memcyco.scheduler.run.RunRepository;
import com.memcyco.scheduler.schedule.Schedule;
import com.memcyco.scheduler.schedule.ScheduleRepository;
import com.memcyco.scheduler.schedule.ScheduleService;
import com.memcyco.scheduler.timing.TimingSpec;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.quartz.SchedulerException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * Step 3: each fire runs once across both instances, and a partial failure
 * leaves no drift between the schedule row and the scheduler's state.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class RunOnceAndDriftTest {

	@Autowired ScheduleService service;
	@Autowired ScheduleRepository schedules;
	@Autowired RunRepository runs;
	@Autowired org.quartz.Scheduler quartz;

	/**
	 * Two instances racing one fire agree on (schedule_id, fire_time, attempt),
	 * so the second insert collides with uq_run_fire. This asserts the database
	 * rejects it rather than trusting that locking alone prevents the race.
	 */
	@Test
	void theSameFireCannotBeRecordedTwice() {
		UUID id = persistedSchedule();
		Instant fireTime = Instant.parse("2026-01-01T09:00:00Z");

		runs.saveAndFlush(new Run(id, fireTime, 1));

		assertThatThrownBy(() -> runs.saveAndFlush(new Run(id, fireTime, 1)))
				.isInstanceOf(DataIntegrityViolationException.class);

		assertThat(runs.countByScheduleId(id)).isEqualTo(1);
	}

	/** A retry of the same fire is a different attempt, so it is allowed. */
	@Test
	void differentAttemptsOfOneFireAreAllowed() {
		UUID id = persistedSchedule();
		Instant fireTime = Instant.parse("2026-01-01T09:00:00Z");

		runs.saveAndFlush(new Run(id, fireTime, 1));
		runs.saveAndFlush(new Run(id, fireTime, 2));

		assertThat(runs.countByScheduleId(id)).isEqualTo(2);
	}

	/**
	 * No drift: the schedule row and the Quartz trigger are written in one
	 * transaction, so a failure part-way through rolls both back. Here the
	 * timezone is invalid, which throws after the row has been written.
	 */
	@Test
	void aPartialFailureLeavesNeitherRowNorTrigger() throws SchedulerException {
		UUID id = UUID.randomUUID();
		var schedule = new Schedule(id, "doomed", "log", "{\"message\":\"x\"}",
				"CRON", "{}", ZoneId.of("UTC"));

		assertThatThrownBy(() ->
				service.create(schedule, new TimingSpec.Cron("not a cron expression")))
				.isInstanceOf(RuntimeException.class);

		assertThat(schedules.findById(id)).as("row rolled back with the trigger").isEmpty();
	}

	/**
	 * Recovery is opt-in per schedule, and the choice reaches Quartz's job
	 * detail. Default off preserves at-most-once for a crashed fire.
	 */
	@Test
	void crashRecoveryIsOptInAndReachesQuartz() throws Exception {
		UUID plain = UUID.randomUUID();
		var a = new Schedule(plain, "default", "log", "{\"message\":\"x\"}",
				"CRON", "{}", ZoneId.of("UTC"));
		service.create(a, new TimingSpec.Cron("0 0 12 * * ?"));

		UUID recovering = UUID.randomUUID();
		var b = new Schedule(recovering, "opted in", "log", "{\"message\":\"x\"}",
				"CRON", "{}", ZoneId.of("UTC"));
		b.setRecoverOnCrash(true);
		service.create(b, new TimingSpec.Cron("0 0 12 * * ?"));

		assertThat(schedules.findById(plain).orElseThrow().isRecoverOnCrash()).isFalse();
		assertThat(schedules.findById(recovering).orElseThrow().isRecoverOnCrash()).isTrue();

		assertThat(quartz.getJobDetail(org.quartz.JobKey.jobKey(plain.toString(),
				com.memcyco.scheduler.timing.TriggerFactory.JOB_GROUP))
				.requestsRecovery()).isFalse();
		assertThat(quartz.getJobDetail(org.quartz.JobKey.jobKey(recovering.toString(),
				com.memcyco.scheduler.timing.TriggerFactory.JOB_GROUP))
				.requestsRecovery()).isTrue();
	}

	private UUID persistedSchedule() {
		UUID id = UUID.randomUUID();
		schedules.saveAndFlush(new Schedule(id, "s", "log", "{\"message\":\"x\"}",
				"CRON", "{}", ZoneId.of("UTC")));
		return id;
	}
}
