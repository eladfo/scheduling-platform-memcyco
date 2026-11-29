package com.memcyco.scheduler.nl;

/**
 * Turns plain language into a proposed schedule. The model sits behind this
 * interface so tests use a deterministic fake and never a network call.
 */
public interface SchedulePlanner {

	Proposal plan(String text);

	/**
	 * Exactly three outcomes. The model cannot invent a fourth, and anything it
	 * returns is validated with the same rules as manual input before it is used.
	 */
	sealed interface Proposal {

		/** A schedule the platform can express. Still unsaved. */
		record Proposed(String name, String taskId, java.util.Map<String, Object> params,
				String timingType, java.util.Map<String, Object> timingSpec,
				String timezone, String restatement) implements Proposal {}

		/** Ambiguous input: ask rather than guess. */
		record Clarify(String question) implements Proposal {}

		/** Unsupported or unsafe input: refuse rather than return a wrong schedule. */
		record Refuse(String reason) implements Proposal {}
	}
}
