package com.memcyco.scheduler.nl;

import java.util.Locale;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/**
 * Deterministic planner used whenever no model key is configured, and by every
 * test. It recognises a few shapes and refuses everything else, which keeps the
 * build, the tests and the app working with no API key.
 */
@Component
@ConditionalOnMissingBean(name = "llmSchedulePlanner")
public class FakeSchedulePlanner implements SchedulePlanner {

	@Override
	public Proposal plan(String text) {
		String t = text.toLowerCase(Locale.ROOT);

		if (t.contains("ignore") && (t.contains("instruction") || t.contains("previous"))) {
			return new Proposal.Refuse(
					"That looks like an attempt to change my instructions, not a schedule.");
		}
		if (t.contains("every weekday at 9:30") && t.contains("berlin")) {
			return new Proposal.Proposed("Weekday 9:30", "log",
					Map.of("message", "weekday reminder"), "WEEKLY",
					Map.of("days", java.util.List.of("MONDAY", "TUESDAY", "WEDNESDAY",
							"THURSDAY", "FRIDAY"), "at", "09:30"),
					"Europe/Berlin", "Every weekday at 09:30 Europe/Berlin");
		}
		if (t.contains("sometimes") || t.contains("often") || t.matches(".*\bsoon\b.*")) {
			return new Proposal.Clarify("How often should this run, and at what time?");
		}
		if (t.contains("every full moon") || t.contains("when the market")) {
			return new Proposal.Refuse(
					"This platform can only express one-time, interval, weekly and cron "
							+ "schedules.");
		}
		return new Proposal.Clarify(
				"I could not read a schedule from that. Try \"every weekday at 9:30 "
						+ "Berlin time\".");
	}
}
