package com.pingme.notification.application;

/**
 * Stage 7 — A delivery failure that is likely to succeed if retried later.
 *
 * <p>Typical causes: network timeout, connection refused, a DNS hiccup, a provider rate limit
 * (HTTP 429), a provider briefly unavailable (HTTP 502/503/504).
 *
 * <p>The worker answers this by putting the job back in the queue with an exponentially growing
 * delay, until {@code pingme.retry.max-attempts} is reached. After that, even a transient failure
 * is treated as final and the job goes to the dead letter queue — patience has to be bounded, or a
 * permanently broken dependency fills the queue forever.
 *
 * <p>Rule of thumb for adapter authors: <b>when in doubt, throw this one.</b> A wrongly-retried
 * permanent error costs a couple of pointless attempts; a wrongly-abandoned transient error loses
 * a notification the user was waiting for.
 */
public final class TransientNotificationException extends NotificationException {

	public TransientNotificationException(String message) {
		super(message);
	}

	public TransientNotificationException(String message, Throwable cause) {
		super(message, cause);
	}

}
