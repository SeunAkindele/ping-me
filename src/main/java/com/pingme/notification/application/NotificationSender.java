package com.pingme.notification.application;

/**
 * Stage 6/9 — The <b>port</b> for sending a reminder notification.
 *
 * <p>An interface describes <em>what</em> the application needs without saying <em>how</em>. The
 * reminder module's worker calls {@link #send(ReminderNotification)}; the implementation chooses
 * the channel — a console log today, SMTP later, push notifications eventually.
 *
 * <h3>Dependency inversion across two modules</h3>
 *
 * <pre>
 *   reminder.application.ReminderJobService ──▶ NotificationSender  (this interface)
 *                                                      ▲
 *            notification.infrastructure.ConsoleNotificationSender ─┘  implements
 * </pre>
 *
 * <p>Nothing in the reminder module names a concrete sender, and nothing in the notification module
 * names the worker. They meet at this interface. Switching to real email means writing
 * {@code SmtpNotificationSender}, marking it {@code @Primary} or putting it behind a Spring profile,
 * and changing no other file.
 *
 * <p>The same discipline is worth applying to every external integration in a backend — email, SMS,
 * payments, push, object storage. It is what makes it possible to swap a provider, add a fallback,
 * or test with a fake instead of a sandbox account. {@code ReminderJobRetryTest} does exactly that:
 * its {@code ScriptedSender} implements this interface and throws on cue, which is how a
 * three-attempt backoff schedule can be verified in under a second.
 */
public interface NotificationSender {

	/**
	 * Delivers a reminder notification.
	 *
	 * <p><b>Classify your failures.</b> Translate provider errors into
	 * {@link TransientNotificationException} when a retry could succeed and
	 * {@link PermanentNotificationException} when it cannot. Any other exception that escapes is
	 * treated by the worker as transient, because an unexpected bug is not evidence that the message
	 * can never be delivered.
	 *
	 * <p><b>Expect to be called more than once for the same reminder.</b> Retries and crash recovery
	 * give <em>at-least-once</em> delivery, not exactly-once. An implementation talking to a real
	 * provider should pass an idempotency key (the job id is a good one) so the provider can discard
	 * duplicates.
	 *
	 * @param notification everything needed to build and deliver the message
	 * @throws TransientNotificationException if delivery failed but may succeed on retry
	 * @throws PermanentNotificationException if delivery can never succeed for this notification
	 */
	void send(ReminderNotification notification);

}
