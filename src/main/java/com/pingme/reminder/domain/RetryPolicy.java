package com.pingme.reminder.domain;

import java.time.Duration;

/**
 * Stage 7/9 — Decides <em>whether</em> a failed job is retried and <em>when</em>.
 *
 * <p>Stage 9 change: the record no longer carries {@code @ConfigurationProperties}. A retry
 * schedule is a business rule — how patient this product is with a flaky provider — and rules do
 * not belong to Spring Boot's property binder. Binding moved to
 * {@code reminder.infrastructure.RetryProperties}, which reads {@code pingme.retry.*} and hands a
 * {@code RetryPolicy} to the context.
 *
 * <p>Small change, real payoff: this class now has no framework on its import list, so
 * {@code RetryPolicyTest} is a plain JUnit test with no Spring context and no database. Every edge
 * of the schedule — the cap, the overflow, a multiplier of exactly 1 — is pinned down in
 * milliseconds. That is what "the domain should not depend on frameworks" buys, in a form you can
 * measure on a stopwatch.
 *
 * <h3>Transient vs. permanent</h3>
 *
 * <p>This policy only applies to <b>transient</b> failures: problems likely to resolve themselves
 * (network timeout, rate limit, HTTP 503). <b>Permanent</b> failures (invalid address, provider
 * refusing this recipient) skip the policy entirely and go straight to the dead letter queue —
 * retrying them wastes worker capacity and, with real email or SMS, damages sender reputation. The
 * classification is made by the adapter that understands the provider; see
 * {@code NotificationException}.
 *
 * <h3>Exponential backoff</h3>
 *
 * <pre>
 *   delay(n) = min(initialBackoff × multiplier^(n − 1), maxBackoff)
 *
 *   With initialBackoff = 30s, multiplier = 2, maxBackoff = 10m:
 *     after attempt 1 fails →  30s
 *     after attempt 2 fails →  60s
 *     after attempt 3 fails → 120s   (only if maxAttempts &gt; 3)
 *     ...
 *     after attempt 6 fails → 10m    (capped)
 * </pre>
 *
 * <p>Why not retry immediately? Because a provider that is down stays down for a while. Hammering
 * it every second makes the outage worse — a retry storm — and burns every attempt within seconds,
 * before the dependency has had any chance to recover. Growing delays give it room to breathe and
 * spread load across time.
 *
 * <p>Production systems add <b>jitter</b>: a random offset, so that ten thousand jobs that failed
 * during the same outage do not all retry on the same second and recreate it. It is left out here
 * to keep the schedule deterministic and the tests readable; it would be one line in
 * {@link #backoffAfter(int)}, and it is the first thing to add before this goes anywhere real.
 *
 * @param maxAttempts    total attempts allowed, including the first (3 = one try plus two retries)
 * @param initialBackoff delay after the first failed attempt
 * @param multiplier     growth factor applied after each further failure
 * @param maxBackoff     upper bound on any single delay
 */
public record RetryPolicy(int maxAttempts, Duration initialBackoff, double multiplier, Duration maxBackoff) {

	/**
	 * Validates on construction, so a nonsensical policy cannot exist.
	 *
	 * <p>Because the binder builds this record at startup, a bad value in
	 * {@code application.properties} fails the application on boot with a clear message, rather
	 * than producing strange retry behaviour weeks later at three in the morning. Validating in the
	 * constructor rather than in a {@code @Validated} annotation keeps the guarantee even for a
	 * policy built by hand in a test.
	 */
	public RetryPolicy {
		if (maxAttempts < 1) {
			throw new IllegalArgumentException("pingme.retry.max-attempts must be at least 1");
		}
		if (initialBackoff == null || initialBackoff.isNegative()) {
			throw new IllegalArgumentException("pingme.retry.initial-backoff must be zero or positive");
		}
		if (multiplier < 1.0) {
			throw new IllegalArgumentException("pingme.retry.multiplier must be at least 1.0");
		}
		if (maxBackoff == null || maxBackoff.compareTo(initialBackoff) < 0) {
			throw new IllegalArgumentException("pingme.retry.max-backoff must be at least initial-backoff");
		}
	}

	/**
	 * May this job be tried again, given that it has already been attempted {@code attemptsMade}
	 * times?
	 *
	 * @param attemptsMade attempts already consumed, including the one that just failed
	 */
	public boolean canRetry(int attemptsMade) {
		return attemptsMade < maxAttempts;
	}

	/**
	 * How long to wait before the next attempt.
	 *
	 * <p>The arithmetic is done in {@code double} milliseconds and capped <em>before</em>
	 * converting back to a {@link Duration}. That order matters: {@code 2^1000} overflows a
	 * {@code long}, and an overflowed delay is negative — which would mean "retry immediately" and
	 * turn the backoff into the retry storm it exists to prevent. {@code RetryPolicyTest} pins this
	 * case down explicitly.
	 *
	 * @param attemptsMade attempts already consumed; must be at least 1
	 * @return the delay, never longer than {@link #maxBackoff()}
	 */
	public Duration backoffAfter(int attemptsMade) {
		if (attemptsMade < 1) {
			throw new IllegalArgumentException("attemptsMade must be at least 1");
		}
		double delayMillis = initialBackoff.toMillis() * Math.pow(multiplier, attemptsMade - 1);
		double cappedMillis = Math.min(delayMillis, maxBackoff.toMillis());
		return Duration.ofMillis((long) cappedMillis);
	}

}
