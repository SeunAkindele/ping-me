package com.pingme.notification.application;

/**
 * Stage 6/7 — A notification delivery failed.
 *
 * <p>This type exists so the worker has a small, predictable set of failures to reason about.
 * Without it, {@code ReminderJobService} would need to know about {@code IOException},
 * {@code SocketTimeoutException}, a Twilio SDK exception, a SendGrid one, and so on — one per
 * provider, forever. A domain exception wraps infrastructure exceptions so that business logic
 * handles a couple of cases rather than a dozen.
 *
 * <h3>The one question that matters: will retrying help?</h3>
 *
 * <p>Only the adapter talking to the provider can answer that, because only it understands the
 * provider's error codes. So the adapter expresses its answer in the <em>type</em> it throws:
 *
 * <ul>
 *   <li>{@link TransientNotificationException} — probably temporary (timeout, connection reset,
 *       HTTP 429/503). The worker retries with backoff.</li>
 *   <li>{@link PermanentNotificationException} — retrying cannot succeed (invalid address,
 *       recipient unsubscribed, HTTP 400). The worker dead-letters the job immediately.</li>
 * </ul>
 *
 * <p>Encoding the decision in the type, rather than in a status code the worker has to interpret,
 * puts the knowledge where the knowledge is. The worker stays free of provider trivia and the
 * adapter stays free of retry policy.
 *
 * <p>The class is {@code sealed}, so those two subtypes are the only ones that can exist: every
 * {@code NotificationException} the worker catches is provably one of them, and introducing a third
 * kind is a compile-time decision somebody has to review rather than a surprise in production. It
 * is {@code abstract} so nobody can throw an unclassified failure.
 */
public abstract sealed class NotificationException extends RuntimeException
		permits TransientNotificationException, PermanentNotificationException {

	protected NotificationException(String message) {
		super(message);
	}

	protected NotificationException(String message, Throwable cause) {
		super(message, cause);
	}

}
