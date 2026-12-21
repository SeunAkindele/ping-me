package com.pingme.reminder.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * Stage 6/7/9 — A unit of work in the database-backed queue: plain Java, no framework.
 *
 * <p>In production a "job" or "message" lives in RabbitMQ, SQS or Kafka. Here the same concept is
 * a row in PostgreSQL, so the pattern can be learned without extra infrastructure. The table is the
 * queue; each row is a message. {@code ReminderJobEntity} in infrastructure is the mapping; this
 * class is the behaviour.
 *
 * <h3>Why jobs are separate from reminders</h3>
 *
 * <p>A {@link Reminder} is a <b>business entity</b>: it belongs to a person and has a title and a
 * time. A {@code ReminderJob} is an <b>operational artifact</b>: it tracks the work of delivering
 * that reminder. Keeping them apart means the reminders table carries no worker metadata, the job
 * table is shaped for the worker's queries, retry columns were added in Stage 7 without touching
 * reminders, and every attempt leaves a record.
 *
 * <h3>Stage 9 — a reminder id, not a reminder</h3>
 *
 * <p>The field was {@code @ManyToOne(fetch = LAZY) private Reminder reminder}. It is now
 * {@code private final Long reminderId}. Lazy loading was a workaround for a modelling mistake:
 * the job never needed the reminder <em>object</em> while being claimed or retried, only its id.
 * With an id there is no proxy, no lazy-load trap, and no risk of an N+1 query when a worker claims
 * fifty jobs at once. Where the full reminder is genuinely needed — building the notification —
 * {@code ReminderJobService} loads it explicitly through the reminder port.
 *
 * <h3>Lifecycle</h3>
 *
 * <pre>
 *   Scheduler claims reminder   → job created (QUEUED, attempts = 0, nextAttemptAt = now)
 *   Worker claims job           → PROCESSING, attempts + 1, startedAt = now
 *   Send succeeds               → COMPLETED;  reminder → SENT
 *   Transient failure, attempts left
 *                               → QUEUED again, lastError set, nextAttemptAt = now + backoff
 *   Permanent failure, or no attempts left
 *                               → FAILED (dead letter); reminder → FAILED
 * </pre>
 *
 * <h3>Why the entity owns these transitions, not the service</h3>
 *
 * <p>Each method below changes several fields that must stay consistent with one another. A retry
 * sets status, error and next attempt time together; a completion clears the processing lease.
 * Keeping that inside the object means no caller can perform half of it — such as moving a job back
 * to QUEUED but forgetting to push {@code nextAttemptAt} forward, which would spin the worker in an
 * instant-retry loop. A service with six setters cannot make that guarantee.
 *
 * <p>Time is a parameter, never {@code Instant.now()} read inside. That keeps the domain
 * deterministic and lets a test step the clock forward thirty seconds instead of sleeping.
 */
public final class ReminderJob {

	/**
	 * Upper bound on the stored error message. Provider errors can be enormous — stack dumps, full
	 * HTTP response bodies — and capping keeps rows small so one noisy integration cannot bloat
	 * the table.
	 */
	static final int MAX_ERROR_LENGTH = 1000;

	private final Long id;
	private final Long reminderId;
	private final Instant createdAt;

	private ReminderJobStatus status;
	private Instant processedAt;
	private int attemptCount;
	private String lastError;
	private Instant nextAttemptAt;
	private Instant startedAt;

	private ReminderJob(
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
		this.reminderId = Objects.requireNonNull(reminderId, "reminderId is required");
		this.status = Objects.requireNonNull(status, "status is required");
		this.createdAt = Objects.requireNonNull(createdAt, "createdAt is required");
		this.processedAt = processedAt;
		this.attemptCount = attemptCount;
		this.lastError = lastError;
		this.nextAttemptAt = Objects.requireNonNull(nextAttemptAt, "nextAttemptAt is required");
		this.startedAt = startedAt;
	}

	/**
	 * Enqueues work for a reminder the scheduler has just claimed.
	 *
	 * <p>Takes the {@link Reminder} rather than a bare id so the invariant "a job only exists for a
	 * stored reminder" is checked here instead of being assumed. {@code nextAttemptAt = createdAt}
	 * makes the job eligible immediately; every retry pushes that timestamp forward.
	 */
	public static ReminderJob create(Reminder reminder) {
		Objects.requireNonNull(reminder, "reminder is required");
		Long reminderId = Objects.requireNonNull(reminder.getId(), "reminder must be stored before it is enqueued");
		Instant now = Instant.now();
		return new ReminderJob(null, reminderId, ReminderJobStatus.QUEUED, now, null, 0, null, now, null);
	}

	/** Rebuilds a job from stored state. Called by {@code ReminderJobMapper}. */
	public static ReminderJob restore(
			Long id,
			Long reminderId,
			ReminderJobStatus status,
			Instant createdAt,
			Instant processedAt,
			int attemptCount,
			String lastError,
			Instant nextAttemptAt,
			Instant startedAt) {
		Objects.requireNonNull(id, "id is required");
		return new ReminderJob(id, reminderId, status, createdAt, processedAt, attemptCount, lastError,
				nextAttemptAt, startedAt);
	}

	/**
	 * A worker has claimed this job: {@code QUEUED → PROCESSING}.
	 *
	 * <p>This is where an attempt is <b>spent</b> — counted at claim time, before any network call.
	 * That ordering is deliberate. If the counter were incremented on failure instead, a job that
	 * kills the worker mid-send would never record an attempt and would be retried forever. Counting
	 * on claim means even a crash costs an attempt, so a poison job eventually reaches
	 * {@code maxAttempts} and is parked.
	 *
	 * <p>{@code startedAt} opens the processing lease that stuck-job recovery measures against.
	 */
	public void markProcessing(Instant now) {
		Objects.requireNonNull(now, "now is required");
		transitionTo(ReminderJobStatus.PROCESSING);
		this.attemptCount++;
		this.startedAt = now;
	}

	/**
	 * Delivered: {@code PROCESSING → COMPLETED}. In queue terms, the consumer acks the message.
	 * The lease is cleared so recovery never looks at this row again.
	 */
	public void markCompleted(Instant now) {
		Objects.requireNonNull(now, "now is required");
		transitionTo(ReminderJobStatus.COMPLETED);
		this.processedAt = now;
		this.startedAt = null;
	}

	/**
	 * Stage 7 — A transient failure with attempts remaining: {@code PROCESSING → QUEUED}.
	 *
	 * <p>The job returns to the queue but stays invisible to workers until {@code retryAt}. A nack
	 * with requeue, plus a delay. Exponential backoff lives entirely in that one timestamp — there
	 * is no retry thread and nothing sleeps.
	 *
	 * @param error   why this attempt failed
	 * @param retryAt when the job becomes eligible again; rejected if it is in the past, because a
	 *                backoff that has already elapsed is not a backoff
	 * @param now     the failure time
	 */
	public void scheduleRetry(String error, Instant retryAt, Instant now) {
		Objects.requireNonNull(retryAt, "retryAt is required");
		Objects.requireNonNull(now, "now is required");
		if (retryAt.isBefore(now)) {
			throw new IllegalArgumentException("retryAt must not be before now");
		}
		transitionTo(ReminderJobStatus.QUEUED);
		this.lastError = truncate(error);
		this.nextAttemptAt = retryAt;
		this.startedAt = null;
	}

	/**
	 * Stage 7 — Give up: {@code PROCESSING → FAILED}. The job is now in the dead letter queue and
	 * will not be retried automatically.
	 *
	 * <p>Reached two ways: a permanent error (retrying cannot help) or a transient error after the
	 * last allowed attempt. {@code processedAt} is set because the job is finished, even though it
	 * finished badly.
	 */
	public void markFailed(String error, Instant now) {
		Objects.requireNonNull(now, "now is required");
		transitionTo(ReminderJobStatus.FAILED);
		this.lastError = truncate(error);
		this.processedAt = now;
		this.startedAt = null;
	}

	public Long getId() {
		return id;
	}

	public Long getReminderId() {
		return reminderId;
	}

	public ReminderJobStatus getStatus() {
		return status;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	/** When the job reached a terminal state. Null while QUEUED or PROCESSING, including mid-backoff. */
	public Instant getProcessedAt() {
		return processedAt;
	}

	public int getAttemptCount() {
		return attemptCount;
	}

	/**
	 * The most recent failure reason. Kept even after a later success, as evidence the job needed
	 * retries; on a FAILED job it is the explanation an operator reads.
	 */
	public String getLastError() {
		return lastError;
	}

	/** Earliest moment a worker may claim this job. The whole of backoff is this one field. */
	public Instant getNextAttemptAt() {
		return nextAttemptAt;
	}

	/** When the current attempt was claimed; how recovery spots a job whose worker died. */
	public Instant getStartedAt() {
		return startedAt;
	}

	private void transitionTo(ReminderJobStatus next) {
		if (!status.canTransitionTo(next)) {
			throw new IllegalStateException("Cannot move job from %s to %s".formatted(status, next));
		}
		this.status = next;
	}

	private static String truncate(String error) {
		if (error == null || error.isBlank()) {
			return "Unknown error";
		}
		return error.length() <= MAX_ERROR_LENGTH ? error : error.substring(0, MAX_ERROR_LENGTH);
	}

	@Override
	public boolean equals(Object other) {
		if (this == other) {
			return true;
		}
		if (!(other instanceof ReminderJob job)) {
			return false;
		}
		return id != null && id.equals(job.id);
	}

	@Override
	public int hashCode() {
		return getClass().hashCode();
	}

	@Override
	public String toString() {
		return "ReminderJob{id=%s, reminderId=%s, status=%s, attempts=%d}"
				.formatted(id, reminderId, status, attemptCount);
	}

}
