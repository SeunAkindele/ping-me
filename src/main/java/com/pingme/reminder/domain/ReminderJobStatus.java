package com.pingme.reminder.domain;

/**
 * Stage 6/7 — Lifecycle of a job in the database-backed queue.
 *
 * <pre>
 *                  ┌──────── retry (transient failure, attempts left) ────────┐
 *                  ▼                                                          │
 *   (scheduler) QUEUED ──claim──→ PROCESSING ──success──→ COMPLETED           │
 *                                     │  │                                    │
 *                                     │  └────────────────────────────────────┘
 *                                     │
 *                                     └──permanent failure / attempts exhausted──→ FAILED (dead letter)
 * </pre>
 *
 * <ul>
 *   <li>{@code QUEUED} — waiting. Either a new job or a failed one serving out its backoff; the
 *       job's {@code nextAttemptAt} decides when a worker may take it.</li>
 *   <li>{@code PROCESSING} — a worker holds this job and is sending the notification.</li>
 *   <li>{@code COMPLETED} — delivered. Terminal.</li>
 *   <li>{@code FAILED} — will not be retried automatically: the error was permanent, or every
 *       allowed attempt failed. Terminal. In queue vocabulary these rows <em>are</em> the
 *       <b>dead letter queue</b>: parked messages kept for a human to inspect, diagnose and
 *       possibly replay.</li>
 * </ul>
 */
public enum ReminderJobStatus {

	QUEUED,
	PROCESSING,
	COMPLETED,
	FAILED;

	/**
	 * Guards the transitions. In broker terms:
	 *
	 * <ul>
	 *   <li>QUEUED → PROCESSING — the consumer receives the message.</li>
	 *   <li>PROCESSING → COMPLETED — the consumer acknowledges (acks) it.</li>
	 *   <li>PROCESSING → QUEUED — the consumer nacks with requeue, plus a delay (Stage 7).</li>
	 *   <li>PROCESSING → FAILED — the message is routed to the dead letter queue.</li>
	 * </ul>
	 *
	 * <p>Note what is absent: {@code FAILED → QUEUED}. Automatic retries never resurrect a
	 * dead-lettered job, because the thing that put it there was "we are out of attempts" or "this
	 * can never work". Replaying from the DLQ is an operator decision, and it would be its own
	 * explicitly named method so that it shows up in a code review.
	 */
	public boolean canTransitionTo(ReminderJobStatus next) {
		return switch (this) {
			case QUEUED -> next == PROCESSING;
			case PROCESSING -> next == COMPLETED || next == QUEUED || next == FAILED;
			case COMPLETED, FAILED -> false;
		};
	}

}
