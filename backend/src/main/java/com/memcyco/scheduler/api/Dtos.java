package com.memcyco.scheduler.api;

import com.memcyco.scheduler.run.Run;
import com.memcyco.scheduler.schedule.Schedule;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class Dtos {

	/** The one shape a schedule arrives in, from the form or from the model. */
	public record ScheduleRequest(String name, String taskId, Map<String, Object> params,
			String timingType, Map<String, Object> timingSpec, String timezone,
			Boolean recoverOnCrash) {}

	public record ScheduleView(UUID id, String name, String taskId, String timingType,
			String description, String timezone, Instant nextRunAt, String status,
			String lastRunStatus) {

		public static ScheduleView of(Schedule s, String description, String lastRunStatus) {
			return new ScheduleView(s.getId(), s.getName(), s.getTaskId(), s.getTimingType(),
					description, s.getZone().getId(), s.getNextRunAt(),
					s.getStatus().name(), lastRunStatus);
		}
	}

	public record RunView(UUID id, Instant fireTime, Instant startedAt, Instant endedAt,
			String status, int attempt, String error) {

		public static RunView of(Run r) {
			return new RunView(r.getId(), r.getFireTime(), r.getStartedAt(), r.getEndedAt(),
					r.getStatus().name(), r.getAttempt(), r.getError());
		}
	}

	public record TaskView(String id, String displayName, List<ParamView> schema) {}

	public record ParamView(String name, String type, boolean required, String description) {}

	public record PreviewRequest(String timingType, Map<String, Object> timingSpec,
			String timezone) {}

	public record PreviewResponse(String description, List<Instant> runs) {}

	/** Field-keyed so the UI can show a server error against the right input. */
	public record ErrorResponse(String message, Map<String, String> fieldErrors) {}

	private Dtos() {}
}
