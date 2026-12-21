package com.pingme.reminder.infrastructure;

import com.pingme.reminder.domain.RetryPolicy;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Stage 9 — Binds {@code pingme.retry.*} and hands the domain a {@link RetryPolicy}.
 *
 * <p>This small class is the clearest illustration in the project of what a layer boundary is for.
 * Before Stage 9 there was one type doing two jobs: {@code RetryPolicy} was annotated
 * {@code @ConfigurationProperties} <em>and</em> contained the backoff rules. That works, and it is
 * what most Spring tutorials would show. The cost is that the business rule imported
 * {@code org.springframework.boot}.
 *
 * <p>Splitting it gives each half one job:
 *
 * <pre>
 *   RetryProperties  (infrastructure)   where the numbers come from — a properties file, env vars,
 *                                       a config server
 *   RetryPolicy      (domain)           what the numbers mean — can this retry, and how long does
 *                                       it wait
 * </pre>
 *
 * <p>The payoff is measurable: {@code RetryPolicyTest} is a plain JUnit test with no Spring context
 * and no database, because the class it tests has no framework in it. One annotation moved, and a
 * test suite went from seconds to milliseconds.
 *
 * <p>Note that the {@code @ConfigurationProperties} prefix strings in {@code RetryPolicy}'s
 * validation messages are deliberate: the values do come from there, and an error that names the
 * property the operator has to fix is worth a small leak of vocabulary into a message string.
 */
@ConfigurationProperties(prefix = "pingme.retry")
public record RetryProperties(int maxAttempts, Duration initialBackoff, double multiplier, Duration maxBackoff) {

	/**
	 * Converts bound configuration into the domain's policy object.
	 *
	 * <p>Validation lives in {@link RetryPolicy}'s own constructor, so it runs here at startup and
	 * equally for a policy a test builds by hand. A bad property value fails the application on boot
	 * with a message naming the property, instead of producing strange retry behaviour weeks later.
	 */
	RetryPolicy toPolicy() {
		return new RetryPolicy(maxAttempts, initialBackoff, multiplier, maxBackoff);
	}

}
