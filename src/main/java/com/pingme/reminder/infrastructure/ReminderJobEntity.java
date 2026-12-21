package com.pingme.reminder.infrastructure;

import com.pingme.reminder.domain.ReminderJobStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Stage 9 — JPA mapping of one row in {@code reminder_jobs}: one message in the queue.
 *
 * <p>Like {@link ReminderEntity}, this is a typed view of a table with no behaviour. The lifecycle
 * rules live in {@link com.pingme.reminder.domain.ReminderJob}.
 *
 * <p>The {@code @ManyToOne(LAZY) Reminder} association from Stage 6–8 is now a plain
 * {@code Long reminderId}. The worker never needed the reminder object while claiming, retrying or
 * dead-lettering a job — only its own columns — so the lazy proxy was solving a problem the model
 * had created. Where the full reminder is genuinely needed (building the notification),
 * {@code ReminderJobService} loads it explicitly through the reminder port, and a reader can see
 * the query in the code.
 *
 * <p>The foreign key in PostgreSQL is unchanged, including its {@code ON DELETE CASCADE} (see
 * {@code V6__cascade_delete_reminder_jobs.sql}). Deleting a reminder still deletes its jobs — in
 * one statement, enforced by the database for every client, rather than by Hibernate loading each
 * job into memory to delete it. That was already the better design; dropping the association makes
 * it the only one.
 *
 * <p>Six of these columns are mutable, because they are exactly the bookkeeping an attempt
 * rewrites: status, timings, attempt count and last error. {@link ReminderJobMapper#applyChanges}
 * is the only writer.
 */
@Entity
@Table(name = "reminder_jobs")
public class ReminderJobEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "reminder_id", nullable = false, updatable = false)
	private Long reminderId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private ReminderJobStatus status;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "processed_at")
	private Instant processedAt;

	@Column(name = "attempt_count", nullable = false)
	private int attemptCount;

	@Column(name = "last_error")
	private String lastError;

	@Column(name = "next_attempt_at", nullable = false)
	private Instant nextAttemptAt;

	@Column(name = "started_at")
	private Instant startedAt;

	protected ReminderJobEntity() {
		// Required by JPA.
	}

	ReminderJobEntity(
			Long id,
			Long reminderId,
			ReminderJobStatus status,
			Instant createdAt,
			Instant processedAt,
			int attemptCount,
			String lastError,
			Instant nextAttemptAt,
			Instant startedAt) {
		this.id = id;
		this.reminderId = reminderId;
		this.status = status;
		this.createdAt = createdAt;
		this.processedAt = processedAt;
		this.attemptCount = attemptCount;
		this.lastError = lastError;
		this.nextAttemptAt = nextAttemptAt;
		this.startedAt = startedAt;
	}

	public Long getId() {
		return id;
	}

	Long getReminderId() {
		return reminderId;
	}

	ReminderJobStatus getStatus() {
		return status;
	}

	Instant getCreatedAt() {
		return createdAt;
	}

	Instant getProcessedAt() {
		return processedAt;
	}

	int getAttemptCount() {
		return attemptCount;
	}

	String getLastError() {
		return lastError;
	}

	Instant getNextAttemptAt() {
		return nextAttemptAt;
	}

	Instant getStartedAt() {
		return startedAt;
	}

	void setStatus(ReminderJobStatus status) {
		this.status = status;
	}

	void setProcessedAt(Instant processedAt) {
		this.processedAt = processedAt;
	}

	void setAttemptCount(int attemptCount) {
		this.attemptCount = attemptCount;
	}

	void setLastError(String lastError) {
		this.lastError = lastError;
	}

	void setNextAttemptAt(Instant nextAttemptAt) {
		this.nextAttemptAt = nextAttemptAt;
	}

	void setStartedAt(Instant startedAt) {
		this.startedAt = startedAt;
	}

}
