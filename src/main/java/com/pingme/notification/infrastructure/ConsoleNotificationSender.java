package com.pingme.notification.infrastructure;

import com.pingme.notification.application.NotificationSender;
import com.pingme.notification.application.PermanentNotificationException;
import com.pingme.notification.application.ReminderNotification;
import com.pingme.notification.application.TransientNotificationException;
import java.util.concurrent.ThreadLocalRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Stage 6/7/9 — Outbound adapter that "sends" notifications by printing them to the console.
 *
 * <p>In a real system this class would call an SMTP service (SES, SendGrid), a push gateway
 * (Firebase) or an SMS provider (Twilio). Printing instead lets you watch the entire flow — claim,
 * enqueue, consume, deliver, retry — without configuring an external account.
 *
 * <h3>The Adapter pattern, concretely</h3>
 *
 * <p>The application declares a port, {@link NotificationSender}. This class plugs into it.
 * Switching to real email is a new class, not an edit to the worker:
 *
 * <pre>
 *   // Console (learning)
 *   {@code @Component}
 *   public class ConsoleNotificationSender implements NotificationSender { ... }
 *
 *   // Real email (production) — add this class and mark it @Primary
 *   {@code @Component @Primary}
 *   public class SmtpNotificationSender implements NotificationSender { ... }
 * </pre>
 *
 * <p>{@code @Component} is here rather than on the interface for the same reason {@code @Entity} is
 * on {@code ReminderEntity} rather than on {@code Reminder}: being a Spring bean is an
 * infrastructure fact, not part of the contract.
 *
 * <h3>Stage 7 — simulated failures (a learning aid, not a feature)</h3>
 *
 * <p>A console never fails, so on its own it cannot demonstrate the retry system. With
 * {@code pingme.notification.console.simulate-failures=true}, a marker in the reminder's title makes
 * this adapter fail deliberately:
 *
 * <pre>
 *   Title contains        Behaviour                         What you should observe
 *   ───────────────────   ───────────────────────────────   ───────────────────────────────────────
 *   [fail-transient]      every attempt fails, transiently  3 attempts with growing delays, then
 *                                                           job FAILED and reminder FAILED
 *   [fail-permanent]      fails permanently                 1 attempt, then straight to FAILED
 *   [flaky]               fails transiently ~50% of tries   usually SENT after one or two retries
 * </pre>
 *
 * <p>A real adapter maps provider responses instead: HTTP 503 or a socket timeout become
 * {@link TransientNotificationException}, HTTP 400 "invalid recipient" becomes
 * {@link PermanentNotificationException}. The simulation is off by default, so a fresh checkout
 * behaves exactly like Stage 6.
 */
@Component
public class ConsoleNotificationSender implements NotificationSender {

	private static final Logger log = LoggerFactory.getLogger(ConsoleNotificationSender.class);

	static final String FAIL_TRANSIENT_MARKER = "[fail-transient]";
	static final String FAIL_PERMANENT_MARKER = "[fail-permanent]";
	static final String FLAKY_MARKER = "[flaky]";

	private final boolean simulateFailures;

	public ConsoleNotificationSender(
			@Value("${pingme.notification.console.simulate-failures:false}") boolean simulateFailures) {
		this.simulateFailures = simulateFailures;
		if (simulateFailures) {
			log.warn("Console notification sender is SIMULATING FAILURES for titles containing {}, {} or {}",
					FAIL_TRANSIENT_MARKER, FAIL_PERMANENT_MARKER, FLAKY_MARKER);
		}
	}

	@Override
	public void send(ReminderNotification notification) {
		if (simulateFailures) {
			simulateFailureIfRequested(notification.title());
		}

		log.info("""
				\n\
				═══════════════════════════════════════════
				  REMINDER NOTIFICATION
				  To:        {} ({})
				  Subject:   Reminder: {}
				  Body:      {}
				  Scheduled: {}
				═══════════════════════════════════════════""",
				notification.recipientEmail(),
				notification.recipientName(),
				notification.title(),
				notification.description() != null ? notification.description() : "(no description)",
				notification.scheduledTime());
	}

	/**
	 * Throws whatever a real provider integration would throw for the marker in the title. Permanent
	 * is checked first, so a title containing both markers behaves like the stricter case.
	 */
	private static void simulateFailureIfRequested(String title) {
		if (title.contains(FAIL_PERMANENT_MARKER)) {
			throw new PermanentNotificationException("Simulated permanent failure: recipient address rejected");
		}
		if (title.contains(FAIL_TRANSIENT_MARKER)) {
			throw new TransientNotificationException("Simulated transient failure: provider timed out");
		}
		if (title.contains(FLAKY_MARKER) && ThreadLocalRandom.current().nextBoolean()) {
			throw new TransientNotificationException("Simulated flaky failure: provider returned 503");
		}
	}

}
