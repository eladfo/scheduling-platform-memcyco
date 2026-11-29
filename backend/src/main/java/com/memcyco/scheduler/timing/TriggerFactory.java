package com.memcyco.scheduler.timing;

import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;
import java.util.UUID;
import org.quartz.CronScheduleBuilder;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.TriggerKey;
import org.quartz.TriggerUtils;
import org.quartz.impl.calendar.BaseCalendar;
import org.springframework.stereotype.Component;

/**
 * Builds the Quartz trigger for a schedule. The trigger produced here is the one
 * that fires in production and the one the preview is computed from, so the
 * "next 5 runs" the user sees cannot drift from what actually happens.
 */
@Component
public class TriggerFactory {

	public static final String JOB_GROUP = "schedules";

	public TriggerKey keyFor(UUID scheduleId) {
		return TriggerKey.triggerKey(scheduleId.toString(), JOB_GROUP);
	}

	/**
	 * Weekly and cron fire at local wall-clock time: Quartz applies the zone to a
	 * cron expression, so a 09:30 trigger stays 09:30 across a DST change rather
	 * than shifting by an hour. Interval and one-time are absolute durations and
	 * deliberately do not re-anchor to the wall clock.
	 */
	public Trigger build(UUID scheduleId, TimingSpec spec, ZoneId zone) {
		TriggerBuilder<Trigger> b = TriggerBuilder.newTrigger().withIdentity(keyFor(scheduleId));
		TimeZone tz = TimeZone.getTimeZone(zone);

		return switch (spec) {
			case TimingSpec.OneTime t -> b.startAt(Date.from(t.at()))
					.withSchedule(SimpleScheduleBuilder.simpleSchedule()
							.withMisfireHandlingInstructionFireNow())
					.build();

			case TimingSpec.Interval i -> {
				SimpleScheduleBuilder s = SimpleScheduleBuilder.simpleSchedule().repeatForever();
				s = switch (i.unit()) {
					case MINUTES -> s.withIntervalInMinutes(i.every());
					case HOURS -> s.withIntervalInHours(i.every());
				};
				yield b.startNow()
						.withSchedule(s.withMisfireHandlingInstructionNextWithRemainingCount())
						.build();
			}

			case TimingSpec.Weekly w -> {
				// Quartz has no multi-day weekly builder, so express it as cron.
				// java.time is MON=1..SUN=7; Quartz cron is SUN=1..SAT=7.
				String days = w.days().stream().sorted()
						.map(d -> String.valueOf((d.getValue() % 7) + 1))
						.reduce((x, y) -> x + "," + y).orElseThrow();
				String cron = "%d %d %d ? * %s".formatted(
						w.at().getSecond(), w.at().getMinute(), w.at().getHour(), days);
				yield b.withSchedule(CronScheduleBuilder.cronSchedule(cron).inTimeZone(tz)
						.withMisfireHandlingInstructionDoNothing()).build();
			}

			case TimingSpec.Cron c -> b.withSchedule(
					CronScheduleBuilder.cronSchedule(c.expression()).inTimeZone(tz)
							.withMisfireHandlingInstructionDoNothing()).build();
		};
	}

	/** The next {@code count} fire times, from the same trigger that fires. */
	public List<java.time.Instant> preview(TimingSpec spec, ZoneId zone, int count) {
		Trigger t = build(UUID.randomUUID(), spec, zone);
		return TriggerUtils.computeFireTimes((org.quartz.spi.OperableTrigger) t,
						new BaseCalendar(), count)
				.stream().map(Date::toInstant).toList();
	}
}
