package com.pingme.notification.application;

/**
 * Stage 7 — A delivery failure that will fail again however often it is retried.
 *
 * <p>Typical causes: a malformed or non-existent recipient address, a recipient who has
 * unsubscribed or blocked the sender, a payload the provider rejects (HTTP 400/422), an account not
 * authorised to send to this destination.
 *
 * <p>The worker answers this by dead-lettering the job straight away, with no retries. Retrying a
 * permanent failure wastes worker capacity, delays jobs that could have succeeded, and with real
 * email or SMS providers it actively harms you: repeated sends to a dead address damage sender
 * reputation and can get an account throttled or suspended.
 */
public final class PermanentNotificationException extends NotificationException {

	public PermanentNotificationException(String message) {
		super(message);
	}

	public PermanentNotificationException(String message, Throwable cause) {
		super(message, cause);
	}

}
