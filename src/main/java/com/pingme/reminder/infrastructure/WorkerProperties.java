package com.pingme.reminder.infrastructure;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Stage 6/7/9 — Knobs for the notification worker, bound from {@code pingme.worker.*}.
 *
 * <p>Separate from {@link SchedulerProperties} because the two loops do different work:
 *
 * <ul>
 *   <li><b>Different cadence.</b> The scheduler scans for due reminders — every 30s is plenty. The
 *       worker drains the queue — every 10s means faster delivery.</li>
 *   <li><b>Different cost.</b> Scanning is an index lookup; sending is network I/O. They scale
 *       along different axes.</li>
 *   <li><b>Independent tuning.</b> You can raise the worker's batch size or frequency without
 *       touching the scheduler.</li>
 * </ul>
 *
 * <h3>{@code processing-timeout} — the "visibility timeout"</h3>
 *
 * <p>How long a job may sit in PROCESSING before the worker assumes the process that claimed it has
 * died. Such a job is put back in the queue, or dead-lettered if it has no attempts left. Same idea
 * as SQS's visibility timeout, or RabbitMQ redelivering an un-acked message when a consumer's
 * connection drops.
 *
 * <p>Choose a value comfortably above the slowest legitimate send. Too short and a job that is
 * merely slow gets reclaimed and delivered twice; too long and a crashed job waits that long for
 * anyone to notice. There is no value that is right for both, which is why it is configuration and
 * not a constant.
 */
@ConfigurationProperties(prefix = "pingme.worker")
public record WorkerProperties(Duration interval, int batchSize, Duration processingTimeout) {

	public WorkerProperties {
		if (interval == null || interval.isZero() || interval.isNegative()) {
			throw new IllegalArgumentException("pingme.worker.interval must be positive");
		}
		if (batchSize < 1) {
			throw new IllegalArgumentException("pingme.worker.batch-size must be at least 1");
		}
		if (processingTimeout == null || processingTimeout.isZero() || processingTimeout.isNegative()) {
			throw new IllegalArgumentException("pingme.worker.processing-timeout must be positive");
		}
	}

}
