package com.pingme.reminder.infrastructure;

import com.pingme.reminder.application.ReminderJobService;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Stage 6/7/9 — Inbound adapter: the background worker that drains the job queue.
 *
 * <h3>Why two background loops? (Scheduler vs. worker)</h3>
 *
 * <p>{@link ReminderScheduler} answers <em>"which reminders are due right now?"</em> This worker
 * answers <em>"which jobs are ready to be executed?"</em> They are separate components because they
 * do fundamentally different work:
 *
 * <pre>
 *   ┌──────────────┬─────────────────────────┬─────────────────────────────┐
 *   │              │ Scheduler               │ Worker                      │
 *   ├──────────────┼─────────────────────────┼─────────────────────────────┤
 *   │ Reads        │ reminders table         │ reminder_jobs table         │
 *   │ Speed        │ Fast (index scan)       │ Slow (sends notifications)  │
 *   │ Failure risk │ Low (retries next tick) │ High (must not double-send) │
 *   │ Scaling      │ One instance is enough  │ Can run multiple workers    │
 *   └──────────────┴─────────────────────────┴─────────────────────────────┘
 * </pre>
 *
 * <p>In production the scheduler might be a single cron process and the workers a pool of
 * containers pulling from RabbitMQ or SQS. Here both run in the same JVM on the Spring task
 * scheduler — but the boundary is already drawn, which is what makes that move a deployment change
 * rather than a rewrite.
 *
 * <h3>One tick of the loop</h3>
 *
 * <ol>
 *   <li>{@code recoverStuckJobs(...)} — <b>one transaction:</b> find jobs left PROCESSING longer
 *       than {@code pingme.worker.processing-timeout} (their worker died) and return them to the
 *       queue or the dead letter queue. First, so that a recovered job which is immediately
 *       eligible can be claimed in this same tick.</li>
 *   <li>{@code claimQueuedJobs(now, batchSize)} — <b>one transaction:</b> lock QUEUED jobs whose
 *       {@code nextAttemptAt} has arrived, mark them PROCESSING, commit, return their ids.</li>
 *   <li>For each id, {@code processJob(id, now)} — <b>one transaction per job:</b> load, send,
 *       record success, a scheduled retry, or a dead-letter.</li>
 *   <li>Wait {@code pingme.worker.interval} and repeat.</li>
 * </ol>
 *
 * <h3>Where retries actually happen</h3>
 *
 * <p>There is no retry thread and no {@code Thread.sleep(backoff)}. A failed job is written back to
 * the table as QUEUED with a future {@code nextAttemptAt}, and this same loop picks it up on the
 * first tick after that time. Keeping retry state in the database rather than in memory means a
 * restart loses nothing and any instance can perform the retry — the two properties an in-memory
 * scheduled executor cannot give you.
 *
 * <p>Consequence worth knowing: the effective delay is the backoff <em>rounded up to the next
 * tick</em>. With a 10s interval, a 30s backoff lands somewhere in 30–40s. Fine for reminders;
 * shorten the interval if retry timing needs to be tighter.
 *
 * <p>{@code Instant.now()} is read here, at the edge, and passed inwards. Services and domain
 * objects receive time as a parameter, which is what lets a test advance the clock by six minutes
 * instead of waiting six minutes.
 *
 * <h3>Error isolation</h3>
 *
 * <p>The loop catches exceptions per job, so one poisoned job does not abort the batch: if job #2
 * throws, jobs #3 through #50 are still processed.
 *
 * <p>Send failures never reach that catch — {@code processJob} turns them into retry or
 * dead-letter state itself. Only infrastructure errors do, such as the database going away
 * mid-transaction. Then the transaction rolls back, the job stays PROCESSING, and stuck-job
 * recovery picks it up after the processing timeout. Three layers of failure handling, each for a
 * different class of failure.
 */
@Component
@ConditionalOnProperty(prefix = "pingme.worker", name = "enabled", havingValue = "true", matchIfMissing = true)
public class ReminderJobWorker {

	private static final Logger log = LoggerFactory.getLogger(ReminderJobWorker.class);

	private final ReminderJobService reminderJobService;
	private final WorkerProperties properties;

	public ReminderJobWorker(ReminderJobService reminderJobService, WorkerProperties properties) {
		this.reminderJobService = reminderJobService;
		this.properties = properties;
		log.info(
				"Notification worker enabled: polling every {} after previous tick, batch size {}, processing timeout {}",
				properties.interval(),
				properties.batchSize(),
				properties.processingTimeout());
	}

	/**
	 * One tick. Thin on purpose — every decision lives in {@link ReminderJobService}; this method is
	 * only the trigger and the error boundary.
	 */
	@Scheduled(fixedDelayString = "${pingme.worker.interval}")
	public void processQueuedJobs() {
		// Rescue jobs abandoned by a crashed worker before claiming new work.
		reminderJobService.recoverStuckJobs(Instant.now(), properties.processingTimeout(), properties.batchSize());

		List<Long> claimedJobIds = reminderJobService.claimQueuedJobs(Instant.now(), properties.batchSize());

		for (Long jobId : claimedJobIds) {
			try {
				// A fresh timestamp per job: in a large batch, later jobs start noticeably later, and
				// their backoff should be measured from when *they* failed.
				reminderJobService.processJob(jobId, Instant.now());
			}
			catch (Exception ex) {
				// Catch-all so one broken job cannot abort the rest of the batch. The transaction has
				// rolled back, so the job is still PROCESSING; recoverStuckJobs will requeue it once
				// the processing timeout passes.
				log.error("Unexpected error processing job {}: {}", jobId, ex.getMessage(), ex);
			}
		}
	}

}
