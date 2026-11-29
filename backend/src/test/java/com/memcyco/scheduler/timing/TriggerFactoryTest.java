package com.memcyco.scheduler.timing;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.EnumSet;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Step 1: timing rules, including a daylight-saving transition. */
class TriggerFactoryTest {

	private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
	private final TriggerFactory factory = new TriggerFactory();

	/**
	 * Berlin springs forward 2026-03-29: 02:00 local jumps to 03:00. A 09:30
	 * weekday schedule must stay at 09:30 local on both sides of it, which means
	 * the UTC instant shifts from 08:30Z to 07:30Z.
	 */
	@Test
	void weeklyHoldsWallClockTimeAcrossSpringForward() {
		var spec = new TimingSpec.Weekly(
				EnumSet.of(DayOfWeek.FRIDAY, DayOfWeek.MONDAY), LocalTime.of(9, 30));

		List<Instant> runs = factory.preview(spec, BERLIN, 5);

		assertThat(runs).allSatisfy(run -> {
			ZonedDateTime local = run.atZone(BERLIN);
			assertThat(local.toLocalTime()).isEqualTo(LocalTime.of(9, 30));
		});
	}

	/** The same assertion stated in UTC, so the offset change is explicit. */
	@Test
	void sameWallClockMeansDifferentUtcInstantAcrossDst() {
		var spec = new TimingSpec.Weekly(EnumSet.allOf(DayOfWeek.class), LocalTime.of(9, 30));

		List<Instant> runs = factory.preview(spec, BERLIN, 400);

		Instant winter = runs.stream()
				.filter(r -> BERLIN.getRules().getOffset(r).getTotalSeconds() == 3600)
				.findFirst().orElseThrow();
		Instant summer = runs.stream()
				.filter(r -> BERLIN.getRules().getOffset(r).getTotalSeconds() == 7200)
				.findFirst().orElseThrow();

		assertThat(winter.atZone(ZoneId.of("UTC")).toLocalTime()).isEqualTo(LocalTime.of(8, 30));
		assertThat(summer.atZone(ZoneId.of("UTC")).toLocalTime()).isEqualTo(LocalTime.of(7, 30));
	}

	@Test
	void previewReturnsFiveAscendingRuns() {
		var spec = new TimingSpec.Cron("0 0 12 * * ?");
		List<Instant> runs = factory.preview(spec, BERLIN, 5);

		assertThat(runs).hasSize(5).isSorted();
		assertThat(runs).allSatisfy(r ->
				assertThat(r.atZone(BERLIN).toLocalTime()).isEqualTo(LocalTime.NOON));
	}

	@Test
	void intervalRepeatsAtAFixedDuration() {
		var spec = new TimingSpec.Interval(15, TimingSpec.Interval.Unit.MINUTES);
		List<Instant> runs = factory.preview(spec, BERLIN, 3);

		assertThat(Duration.between(runs.get(0), runs.get(1))).isEqualTo(Duration.ofMinutes(15));
		assertThat(Duration.between(runs.get(1), runs.get(2))).isEqualTo(Duration.ofMinutes(15));
	}

	@Test
	void oneTimeFiresExactlyOnce() {
		Instant at = Instant.now().plus(Duration.ofHours(1)).truncatedTo(java.time.temporal.ChronoUnit.MILLIS);
		List<Instant> runs = factory.preview(new TimingSpec.OneTime(at), BERLIN, 5);

		assertThat(runs).hasSize(1);
		assertThat(runs.get(0)).isEqualTo(at);
	}
}
