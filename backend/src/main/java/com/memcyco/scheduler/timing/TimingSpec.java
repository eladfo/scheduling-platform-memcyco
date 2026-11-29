package com.memcyco.scheduler.timing;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.util.Set;

/**
 * The timing half of a schedule. Sealed: adding a timing type is a deliberate
 * change here and in {@link TriggerFactory}, nowhere else.
 */
public sealed interface TimingSpec {

	record OneTime(Instant at) implements TimingSpec {}

	record Interval(int every, Unit unit) implements TimingSpec {
		public enum Unit { MINUTES, HOURS }
	}

	/** Chosen days, one wall-clock time of day. */
	record Weekly(Set<DayOfWeek> days, LocalTime at) implements TimingSpec {}

	record Cron(String expression) implements TimingSpec {}
}
