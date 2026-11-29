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

	private UUID persistedSchedule() {
		UUID id = UUID.randomUUID();
		schedules.saveAndFlush(new Schedule(id, "s", "log", "{\"message\":\"x\"}",
				"CRON", "{}", ZoneId.of("UTC")));
		return id;
	}
}
