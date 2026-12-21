package com.pingme.notification.infrastructure;

import com.pingme.notification.application.NotificationSender;
import com.pingme.reminder.domain.event.ReminderCreatedEvent;
import com.pingme.reminder.domain.event.ReminderSentEvent;
import com.pingme.shared.infrastructure.AsyncEventConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Stage 8/9 — Inbound adapter: the notification module's reaction to reminder events.
 *
 * <pre>
 *   ReminderService ──publish──▶ ReminderCreatedEvent ──▶ this.onReminderCreated   (confirmation)
 *                                                    └──▶ ReminderAuditListener    (audit trail)
 *
 *   ReminderJobService ─publish─▶ ReminderSentEvent ────▶ this.onReminderSent      (delivery receipt)
 *                                                    └──▶ ReminderAuditListener    (audit trail)
 * </pre>
 *
 * <p>One event, several independent subscribers — fan-out. The publishers never reference this
 * class; Spring finds it by scanning for listener annotations and routes events by their Java type.
 * Delete this class and reminders are still created and delivered. That is what loose coupling
 * means, and it is worth actually trying.
 *
 * <p>Stage 9 placement: an event listener is an <b>inbound adapter</b>, in the same family as a
 * controller or a scheduler — something outside the application decides when it runs. So it belongs
 * in {@code infrastructure}, and its imports show why that is not a technicality: it depends on
 * Spring's event and async machinery, and on the reminder module's published events. Those are
 * integration concerns, not rules.
 *
 * <h3>Why {@code @TransactionalEventListener(phase = AFTER_COMMIT)}</h3>
 *
 * <p>A plain {@code @EventListener} runs the instant {@code publishEvent} is called, which is still
 * <em>inside</em> the publisher's transaction. If that transaction later rolled back, the user would
 * already have been told "your reminder is scheduled" for a reminder that does not exist.
 * {@code AFTER_COMMIT} makes Spring hold the event until the commit succeeds and silently drop it on
 * rollback.
 *
 * <p>One caveat worth knowing: if an event is published with no transaction active, an
 * {@code AFTER_COMMIT} listener is skipped entirely (unless {@code fallbackExecution = true}) —
 * events quietly vanish and nothing complains. Both publishers here are {@code @Transactional}, so
 * it does not apply, but it is a classic silent-failure mode.
 *
 * <h3>Why {@code @Async}</h3>
 *
 * <p>These reactions talk to the outside world, which is slow. Running them on the
 * {@link AsyncEventConfig#EVENT_EXECUTOR} pool means {@code POST /reminders} returns as soon as the
 * reminder is committed, and the worker moves to its next job without waiting for a receipt.
 *
 * <h3>Failure handling</h3>
 *
 * <p>Each handler catches its own exceptions. A failed confirmation must not affect the reminder —
 * which is already committed and cannot be undone from here — and being a nice-to-have, it is
 * logged rather than retried. If confirmations ever become mandatory, they belong in the durable job
 * queue, not in an in-memory event. See {@link ReminderSentEvent} for why that distinction matters.
 */
@Component
public class ReminderEventNotificationListener {

	private static final Logger log = LoggerFactory.getLogger(ReminderEventNotificationListener.class);

	/**
	 * Sends the user a "your reminder is scheduled" confirmation.
	 *
	 * <p>Printed to the console, like {@link ConsoleNotificationSender}. Note that it deliberately
	 * does <em>not</em> go through {@link NotificationSender}: that port is the contract for
	 * delivering the reminder itself, with retry and failure classification attached. A confirmation
	 * is a different message with different guarantees, and reusing the port would silently inherit
	 * promises nobody intended to make here.
	 */
	@Async(AsyncEventConfig.EVENT_EXECUTOR)
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void onReminderCreated(ReminderCreatedEvent event) {
		try {
			log.info("""
					\n\
					───────────────────────────────────────────
					  REMINDER SCHEDULED (confirmation)
					  To:        {} ({})
					  Reminder:  #{} "{}"
					  Due at:    {}
					───────────────────────────────────────────""",
					event.recipientEmail(),
					event.recipientName(),
					event.reminderId(),
					event.title(),
					event.scheduledTime());
		}
		catch (RuntimeException ex) {
			log.warn("Could not send confirmation for reminder {}: {}", event.reminderId(), ex.getMessage(), ex);
		}
	}

	/**
	 * Records a delivery receipt for a reminder that was sent.
	 *
	 * <p>In a real system this might update a "last notified" timestamp, increment a usage counter
	 * for billing, or push a websocket update to an open app. Because delivery is at-least-once,
	 * this handler may see the same {@code reminderId} twice; anything stateful here must
	 * de-duplicate on {@link ReminderSentEvent#jobId()}.
	 */
	@Async(AsyncEventConfig.EVENT_EXECUTOR)
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	public void onReminderSent(ReminderSentEvent event) {
		try {
			log.info("Delivery receipt: reminder {} (job {}) delivered to {} on attempt {} at {}",
					event.reminderId(),
					event.jobId(),
					event.recipientEmail(),
					event.attemptCount(),
					event.occurredAt());
		}
		catch (RuntimeException ex) {
			log.warn("Could not record delivery receipt for reminder {}: {}", event.reminderId(), ex.getMessage(), ex);
		}
	}

}
