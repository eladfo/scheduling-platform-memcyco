package com.memcyco.scheduler.schedule;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "schedules")
public class Schedule {

	public enum Status { ACTIVE, PAUSED, COMPLETED }

	@Id
	private UUID id;

	private String name;

	@Column(name = "task_id")
	private String taskId;

	/** Task parameters, validated against the task's declared schema before save. */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(columnDefinition = "jsonb")
	private String params = "{}";

	@Column(name = "timing_type")
	private String timingType;

	/** Serialized TimingSpec. Quartz owns the fire times; this is the definition. */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "timing_spec", columnDefinition = "jsonb")
	private String timingSpec;

	private String timezone;

	@Enumerated(EnumType.STRING)
	private Status status = Status.ACTIVE;

	/**
	 * Display cache only, written after each fire. Quartz's trigger is the truth;
	 * if the two ever disagree, the trigger wins.
	 */
	@Column(name = "next_run_at")
	private Instant nextRunAt;

	@Column(name = "last_run_id")
	private UUID lastRunId;

	/**
	 * Replay a fire that was interrupted by an instance crash. Off by default:
	 * re-running a half-finished side effect is worse than skipping one, so a
	 * schedule opts in only when its task is safe to repeat.
	 */
	@Column(name = "recover_on_crash")
	private boolean recoverOnCrash;

	@Column(name = "created_at")
	private Instant createdAt = Instant.now();

	@Column(name = "updated_at")
	private Instant updatedAt = Instant.now();

	@Version
	private long version;

	protected Schedule() {}

	public Schedule(UUID id, String name, String taskId, String params,
			String timingType, String timingSpec, ZoneId zone) {
		this.id = id;
		this.name = name;
		this.taskId = taskId;
		this.params = params;
		this.timingType = timingType;
		this.timingSpec = timingSpec;
		this.timezone = zone.getId();
	}

	public UUID getId() { return id; }
	public String getName() { return name; }
	public String getTaskId() { return taskId; }
	public String getParams() { return params; }
	public String getTimingType() { return timingType; }
	public String getTimingSpec() { return timingSpec; }
	public ZoneId getZone() { return ZoneId.of(timezone); }
	public Status getStatus() { return status; }
	public Instant getNextRunAt() { return nextRunAt; }
	public UUID getLastRunId() { return lastRunId; }
	public long getVersion() { return version; }
	public boolean isRecoverOnCrash() { return recoverOnCrash; }
	public void setRecoverOnCrash(boolean v) { this.recoverOnCrash = v; }

	public void setStatus(Status s) { this.status = s; this.updatedAt = Instant.now(); }
	public void setNextRunAt(Instant at) { this.nextRunAt = at; }
	public void setLastRunId(UUID id) { this.lastRunId = id; }
}
