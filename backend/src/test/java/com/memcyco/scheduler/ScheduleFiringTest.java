package com.memcyco.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.memcyco.scheduler.run.Run;
import com.memcyco.scheduler.run.RunRepository;
import com.memcyco.scheduler.schedule.Schedule;
import com.memcyco.scheduler.schedule.ScheduleService;
import com.memcyco.scheduler.timing.TimingSpec;
import java.time.Duration;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/** Step 2: create a schedule, let it fire, see the run recorded on real Postgres. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ScheduleFiringTest {

	@Autowired ScheduleService service;
	@Autowired RunRepository runs;

	@Test
	// An interval trigger fires once immediately, then every minute. This asserts
	// that first real fire travels the whole path: trigger -> job -> run row.
	void aScheduleFiresAndTheRunIsRecorded() throws Exception {
		UUID id = UUID.randomUUID();
		var schedule = new Schedule(id, "fires every second", "log",
				"{\"message\":\"hello from the integration test\"}",
				"INTERVAL", "{\"every\":1,\"unit\":\"MINUTES\"}", ZoneId.of("UTC"));

		service.create(schedule, new TimingSpec.Interval(1, TimingSpec.Interval.Unit.MINUTES));

		await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
				assertThat(runs.countByScheduleId(id)).isPositive());

		Run run = runs.findByScheduleIdOrderByFireTimeDesc(id).get(0);
		assertThat(run.getStatus()).isEqualTo(Run.Status.SUCCEEDED);
		assertThat(run.getAttempt()).isEqualTo(1);
		assertThat(run.getStartedAt()).isNotNull();
		assertThat(run.getEndedAt()).isNotNull();
		assertThat(run.getFireTime()).isNotNull();
		assertThat(run.getEndedAt()).isAfterOrEqualTo(run.getStartedAt());
	}
}
