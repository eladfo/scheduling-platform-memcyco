package com.memcyco.scheduler.timing;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Parses the wire form of a timing spec and renders it in plain language. */
public final class TimingSpecs {

	public static TimingSpec parse(String type, Map<String, Object> spec) {
		return switch (type) {
			case "ONE_TIME" -> new TimingSpec.OneTime(Instant.parse(str(spec, "at")));
			case "INTERVAL" -> new TimingSpec.Interval(
					((Number) require(spec, "every")).intValue(),
					TimingSpec.Interval.Unit.valueOf(str(spec, "unit")));
			case "WEEKLY" -> new TimingSpec.Weekly(days(spec), LocalTime.parse(str(spec, "at")));
			case "CRON" -> new TimingSpec.Cron(str(spec, "expression"));
			default -> throw new IllegalArgumentException("Unknown timing type: " + type);
		};
	}

	public static String describe(TimingSpec spec, java.time.ZoneId zone) {
		String zoneName = zone.getId();
		return switch (spec) {
			case TimingSpec.OneTime t -> "Once at " + t.at() + " (" + zoneName + ")";
			case TimingSpec.Interval i -> "Every " + i.every() + " "
					+ i.unit().name().toLowerCase() + (i.every() == 1 ? "" : "");
			case TimingSpec.Weekly w -> "Every " + w.days().stream().sorted()
					.map(d -> d.getDisplayName(java.time.format.TextStyle.SHORT,
							java.util.Locale.ENGLISH))
					.collect(Collectors.joining(", "))
					+ " at " + w.at() + " (" + zoneName + ")";
			case TimingSpec.Cron c -> "Cron " + c.expression() + " (" + zoneName + ")";
		};
	}

	@SuppressWarnings("unchecked")
	private static Set<DayOfWeek> days(Map<String, Object> spec) {
		var raw = (List<String>) require(spec, "days");
		return raw.stream().map(DayOfWeek::valueOf)
				.collect(Collectors.toCollection(LinkedHashSet::new));
	}

	private static String str(Map<String, Object> spec, String key) {
		return String.valueOf(require(spec, key));
	}

	private static Object require(Map<String, Object> spec, String key) {
		Object v = spec.get(key);
		if (v == null) {
			throw new IllegalArgumentException("Missing timing field: " + key);
		}
		return v;
	}

	private TimingSpecs() {}
}
