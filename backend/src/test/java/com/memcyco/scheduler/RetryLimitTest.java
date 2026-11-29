package com.memcyco.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.memcyco.scheduler.run.Run;
import com.memcyco.scheduler.run.RunRepository;
import com.memcyco.scheduler.schedule.Schedule;
import com.memcyco.scheduler.schedule.ScheduleJob;
import com.memcyco.scheduler.schedule.ScheduleService;
import com.memcyco.scheduler.task.AlwaysFailsTask;
import com.memcyco.scheduler.timing.TimingSpec;
import java.time.Duration;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Step 3: a failing task retries with backoff up to the limit, then is marked
 * failed. It never loops.
 */
@SpringBootTest
@Import({ TestcontainersConfiguration.class, AlwaysFailsTask.class })
class RetryLimitTest {

	@Autowired ScheduleService service;
	@Autowired RunRepository runs;

	@Test
	void aFailingTaskStopsAtTheRetryLimit() throws Exception {
		UUID id = UUID.randomUUID();
		// One-time, so the only repeats possible are retries.
		var schedule = new Schedule(id, "doomed", "always-fails", "{}",
				"ONE_TIME", "{}", ZoneId.of("UTC"));
		service.create(schedule, new TimingSpec.OneTime(java.time.Instant.now()));

		await().atMost(Duration.ofSeconds(60)).untilAsserted(() ->
				assertThat(runs.countByScheduleId(id)).isEqualTo(ScheduleJob.MAX_ATTEMPTS));

		// Give it room to loop if the bound were broken.
		Thread.sleep(20_000);

		List<Run> all = runs.findByScheduleIdOrderByFireTimeDesc(id);
		assertThat(all).hasSize(ScheduleJob.MAX_ATTEMPTS);
		assertThat(all).extracting(Run::getAttempt).containsExactlyInAnyOrder(1, 2, 3);

		Run last = all.stream().max(java.util.Comparator.comparingInt(Run::getAttempt))
				.orElseThrow();
		assertThat(last.getStatus()).isEqualTo(Run.Status.FAILED);
		assertThat(last.getError()).contains("deliberate failure");
		assertThat(last.getNextAttemptAt()).as("terminal attempt schedules nothing").isNull();
	}
}
