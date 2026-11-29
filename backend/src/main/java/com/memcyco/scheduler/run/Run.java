package com.memcyco.scheduler.run;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** One attempt at one fire. Retries are new rows, never mutations. */
@Entity
@Table(name = "run_history")
public class Run {

	public enum Status { RUNNING, SUCCEEDED, FAILED, RETRYING }

	@Id
	private UUID id = UUID.randomUUID();

	@Column(name = "schedule_id")
	private UUID scheduleId;

	/** The scheduled instant, never now(). Two instances racing agree on this. */
	@Column(name = "fire_time")
	private Instant fireTime;

	@Column(name = "started_at")
	private Instant startedAt;

	@Column(name = "ended_at")
	private Instant endedAt;

	@Enumerated(EnumType.STRING)
	private Status status;

	private int attempt;

	private String error;

	@Column(name = "next_attempt_at")
	private Instant nextAttemptAt;

	protected Run() {}

	public Run(UUID scheduleId, Instant fireTime, int attempt) {
		this.scheduleId = scheduleId;
		this.fireTime = fireTime;
		this.attempt = attempt;
		this.status = Status.RUNNING;
		this.startedAt = Instant.now();
	}

	public void succeeded() {
		this.status = Status.SUCCEEDED;
		this.endedAt = Instant.now();
	}

	/** Failed, but another attempt is already scheduled for {@code at}. */
	public void retrying(Instant at) {
		this.status = Status.RETRYING;
		this.nextAttemptAt = at;
	}

	public Instant getNextAttemptAt() { return nextAttemptAt; }

	public void failed(String message) {
		this.status = Status.FAILED;
		this.error = message;
		this.endedAt = Instant.now();
	}

	public UUID getId() { return id; }
	public UUID getScheduleId() { return scheduleId; }
	public Instant getFireTime() { return fireTime; }
	public Instant getStartedAt() { return startedAt; }
	public Instant getEndedAt() { return endedAt; }
	public Status getStatus() { return status; }
	public int getAttempt() { return attempt; }
	public String getError() { return error; }
}
