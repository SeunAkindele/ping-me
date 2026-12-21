package com.pingme.reminder.infrastructure;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Stage 5/9 — Knobs for the single reminder claim loop, bound from {@code pingme.scheduler.*}.
 *
 * <p>In {@code infrastructure} because reading a {@code .properties} file is an adapter concern.
 * The application layer receives numbers; it does not know where they came from.
 *
 * <ul>
 *   <li>{@code interval} — the pause after a tick <em>finishes</em> ({@code fixedDelay}), not a
 *       cron expression and not a per-user timer.</li>
 *   <li>{@code batch-size} — how many rows one tick may lock, so a backlog cannot pin the whole
 *       table inside one long transaction.</li>
 * </ul>
 *
 * <p>Validated in the compact constructor, so {@code pingme.scheduler.interval=0s} fails the
 * application at startup with a clear message instead of silently running a zero-delay loop that
 * hammers the database. Configuration is input, and input is validated at the boundary — the same
 * rule as an HTTP request body.
 */
@ConfigurationProperties(prefix = "pingme.scheduler")
public record SchedulerProperties(Duration interval, int batchSize) {

	public SchedulerProperties {
		if (interval == null || interval.isZero() || interval.isNegative()) {
			throw new IllegalArgumentException("pingme.scheduler.interval must be positive");
		}
		if (batchSize < 1) {
			throw new IllegalArgumentException("pingme.scheduler.batch-size must be at least 1");
		}
	}

}
