package com.pingme.reminder.domain.event;

import java.time.Instant;
import java.util.Objects;

/**
 * Stage 8 — Domain event: "a reminder notification was delivered, and the result is committed."
 *
 * <p>Published when a job reaches COMPLETED and its reminder reaches SENT. It is deliberately
 * <b>not</b> published for failed attempts, scheduled retries or dead-lettered jobs: those are
 * different facts and would deserve their own events (a {@code ReminderFailedEvent}, say) if
 * anything needed to react to them. One event type per fact, not one event type with a status
 * field — a listener should not have to inspect a payload to find out whether it cares.
 *
 * <h3>Events are for side effects, not for the main workflow</h3>
 *
 * <p>Notice what this event does <em>not</em> do: it does not cause delivery. Delivery is driven by
 * the {@code reminder_jobs} table, which survives a crash and supports retries. Spring application
 * events live only in memory — if the JVM dies between the commit and the listener running, the
 * event is simply gone. So:
 *
 * <ul>
 *   <li>Work that <b>must</b> happen (sending the reminder) → the durable queue table.</li>
 *   <li>Reactions that are nice to have and can tolerate occasional loss (a delivery receipt, an
 *       audit line, a metrics counter) → in-memory events.</li>
 * </ul>
 *
 * <p>Getting this backwards is one of the most expensive mistakes in event-driven design: a system
 * where the only record of required work is an in-memory event loses that work on every restart,
 * silently, and the gap only shows up as customer complaints.
 *
 * <p>When a reaction does become business-critical, the professional upgrade is the <b>transactional
 * outbox</b>: write the event into an {@code outbox} table in the same transaction as the state
 * change, and let a relay process publish from there. Which is to say — exactly the pattern
 * {@code reminder_jobs} already demonstrates.
 *
 * @param reminderId     the reminder that was delivered
 * @param jobId          the queue job that delivered it; useful for tracing and as an idempotency
 *                       key, since at-least-once delivery means a consumer may see the same
 *                       reminder twice
 * @param userId         owner of the reminder
 * @param recipientEmail address the notification was sent to
 * @param title          reminder title
 * @param attemptCount   which attempt succeeded (1 = first try, 2+ = after retries)
 * @param occurredAt     when delivery was recorded
 */
public record ReminderSentEvent(
		Long reminderId,
		Long jobId,
		Long userId,
		String recipientEmail,
		String title,
		int attemptCount,
		Instant occurredAt) {

	public ReminderSentEvent {
		Objects.requireNonNull(reminderId, "reminderId is required");
		Objects.requireNonNull(jobId, "jobId is required");
		Objects.requireNonNull(userId, "userId is required");
		Objects.requireNonNull(occurredAt, "occurredAt is required");
		if (attemptCount < 1) {
			throw new IllegalArgumentException("attemptCount must be at least 1 for a delivered reminder");
		}
	}

}
