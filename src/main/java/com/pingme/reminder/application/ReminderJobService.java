package com.pingme.reminder.application;

import com.pingme.notification.application.NotificationSender;
import com.pingme.notification.application.PermanentNotificationException;
import com.pingme.notification.application.ReminderNotification;
import com.pingme.reminder.domain.Reminder;
import com.pingme.reminder.domain.ReminderJob;
import com.pingme.reminder.domain.ReminderJobRepository;
import com.pingme.reminder.domain.ReminderJobStatus;
import com.pingme.reminder.domain.ReminderRepository;
import com.pingme.reminder.domain.RetryPolicy;
import com.pingme.reminder.domain.event.ReminderSentEvent;
import com.pingme.user.application.UserAccount;
import com.pingme.user.application.UserDirectory;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stage 6/7/8 — The <b>consumer</b>: claims jobs, sends notifications, records results, and decides
 * what happens when a send fails.
 *
 * <p>{@link ReminderClaimService} produces jobs; this service consumes them. It is the most
 * intricate class in the project, so it is worth reading its three methods as three separate
 * concerns: claim (fast, batched), process (slow, one at a time), recover (repair after a crash).
 *
 * <h3>Transaction design: why claiming and processing are separate</h3>
 *
 * <ul>
 *   <li>{@link #claimQueuedJobs(Instant, int)} — <b>fast:</b> lock rows, mark PROCESSING, commit,
 *       release locks.</li>
 *   <li>{@link #processJob(Long, Instant)} — <b>slow:</b> load, send over the network, record the
 *       outcome, commit. One transaction per job.</li>
 * </ul>
 *
 * <p>In one big transaction, a slow provider would hold row locks for seconds or minutes and block
 * every other worker. The cost of splitting them is a gap: a crash between the two leaves a job
 * PROCESSING with nobody working on it. {@link #recoverStuckJobs(Instant, Duration, int)} closes
 * that gap, and the pair is a good example of how one design decision creates the need for another —
 * splitting the transaction is not free, it buys throughput and owes you a recovery path.
 *
 * <h3>Stage 7 — the retry decision</h3>
 *
 * <pre>
 *   send()
 *    ├─ succeeds ──────────────────────────────→ job COMPLETED, reminder SENT
 *    ├─ PermanentNotificationException ────────→ job FAILED (DLQ), reminder FAILED
 *    └─ TransientNotificationException
 *       or any unexpected RuntimeException
 *        ├─ attempts left (RetryPolicy) ───────→ job QUEUED, nextAttemptAt = now + backoff,
 *        │                                       reminder stays PROCESSING
 *        └─ attempts exhausted ────────────────→ job FAILED (DLQ), reminder FAILED
 * </pre>
 *
 * <p>Unexpected exceptions are treated as <em>transient</em> on purpose. A bug, or a provider error
 * an adapter forgot to classify, is not evidence that the message can never be delivered — and
 * {@code maxAttempts} still bounds the damage. Treating the unknown as permanent would silently
 * drop notifications every time someone missed a case.
 *
 * <h3>Delivery guarantee: at-least-once</h3>
 *
 * <p>Retries plus crash recovery mean a reminder is delivered <em>at least</em> once, not
 * <em>exactly</em> once. The classic example: the provider accepts the email, then the database
 * commit fails. The job is retried and the user gets a second copy. Exactly-once across a database
 * and an external provider is not achievable in general — the two cannot commit together. Real
 * systems get close by sending an <b>idempotency key</b> (the job id works) so the provider
 * discards duplicates. Knowing which guarantee you actually have, and saying it out loud, is the
 * senior-engineering part.
 *
 * <h3>Stage 9 — three lookups instead of one JOIN FETCH</h3>
 *
 * <p>Stage 6 loaded job, reminder and user in a single {@code JOIN FETCH} query, because the JPA
 * entities were associated. With the associations replaced by ids, {@link #processJob} makes three
 * explicit calls: job, reminder, recipient. See {@code ReminderJobRepositoryAdapter} for what that
 * costs and what it buys.
 */
@Service
public class ReminderJobService {

	private static final Logger log = LoggerFactory.getLogger(ReminderJobService.class);

	private final ReminderJobRepository reminderJobRepository;
	private final ReminderRepository reminderRepository;
	private final UserDirectory userDirectory;
	private final NotificationSender notificationSender;
	private final RetryPolicy retryPolicy;
	private final ApplicationEventPublisher eventPublisher;

	/**
	 * Six dependencies, every one an abstraction: two domain ports, one published module contract,
	 * one outbound port, one value object of rules, one event bus. Nothing here names a JPA
	 * repository, a database or a notification provider.
	 *
	 * <p>Six is also near the limit of comfort. It is the honest count for a class that coordinates
	 * a queue, an external channel, a retry policy and an event — but if a seventh appears, that is
	 * the signal to split the class, not to widen the constructor.
	 */
	public ReminderJobService(
			ReminderJobRepository reminderJobRepository,
			ReminderRepository reminderRepository,
			UserDirectory userDirectory,
			NotificationSender notificationSender,
			RetryPolicy retryPolicy,
			ApplicationEventPublisher eventPublisher) {
		this.reminderJobRepository = reminderJobRepository;
		this.reminderRepository = reminderRepository;
		this.userDirectory = userDirectory;
		this.notificationSender = notificationSender;
		this.retryPolicy = retryPolicy;
		this.eventPublisher = eventPublisher;
	}

	/**
	 * Claims a batch of QUEUED jobs that are due for an attempt, by moving them to PROCESSING.
	 *
	 * <p>A job still serving out its backoff is filtered out by the query itself — see
	 * {@link ReminderJobRepository#lockQueuedJobs}. Each claimed job spends one attempt here, before
	 * any send is tried; {@link ReminderJob#markProcessing} explains why that ordering matters.
	 *
	 * <p>Returns ids, not objects. Once this transaction commits, the locks are released and the
	 * objects are stale; the worker loads each job fresh inside its own transaction. Returning
	 * entities across a transaction boundary is a classic source of subtle bugs, and the signature
	 * is what prevents it.
	 */
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public List<Long> claimQueuedJobs(Instant now, int batchSize) {
		Objects.requireNonNull(now, "now is required");
		if (batchSize < 1) {
			throw new IllegalArgumentException("batchSize must be at least 1");
		}

		List<ReminderJob> jobs = reminderJobRepository.lockQueuedJobs(now, batchSize);
		for (ReminderJob job : jobs) {
			job.markProcessing(now);
			reminderJobRepository.save(job);
		}

		if (!jobs.isEmpty()) {
			log.info("Claimed {} queued job(s) for processing", jobs.size());
		}
		else {
			log.debug("No queued jobs due at {}", now);
		}

		return jobs.stream().map(ReminderJob::getId).toList();
	}

	/**
	 * Processes one claimed job: sends the notification and records the outcome.
	 *
	 * <p>Each job gets its own transaction, so a failure on job #3 cannot roll back the successful
	 * deliveries of #1 and #2.
	 *
	 * <p><b>Only the {@code send} call is inside the {@code try}.</b> That is deliberate and easy to
	 * get wrong. If marking the job COMPLETED threw — a programming error — a wider {@code try}
	 * would misread it as a delivery failure and schedule a retry of a notification that was in fact
	 * delivered. Keep a {@code try} around the operation whose failure you are classifying, and
	 * nothing else.
	 *
	 * <p>Sender exceptions are caught here and turned into state changes, so they never cross the
	 * transaction boundary. The transaction therefore <em>commits</em>, persisting the retry schedule
	 * or the dead-letter status together with {@code lastError}. Letting the exception propagate
	 * would roll back the very record of the failure.
	 *
	 * @param jobId a job previously claimed by {@link #claimQueuedJobs(Instant, int)}
	 * @param now   current time; drives timestamps and backoff
	 */
	@Transactional
	public void processJob(Long jobId, Instant now) {
		Objects.requireNonNull(jobId, "jobId is required");
		Objects.requireNonNull(now, "now is required");

		ReminderJob job = reminderJobRepository.findById(jobId)
				.orElseThrow(() -> new IllegalStateException("Job not found: " + jobId));

		// Idempotency guard: between the claim and now, stuck-job recovery may already have requeued
		// or dead-lettered this job. Only the holder of a PROCESSING job is allowed to send. Without
		// this check, a slow-but-alive worker and a recovery pass could both deliver the same
		// reminder.
		if (job.getStatus() != ReminderJobStatus.PROCESSING) {
			log.warn("Skipping job {}: expected PROCESSING but found {}", jobId, job.getStatus());
			return;
		}

		Reminder reminder = reminderRepository.findById(job.getReminderId())
				.orElseThrow(() -> new IllegalStateException("Reminder not found: " + job.getReminderId()));
		UserAccount recipient = userDirectory.requireAccount(reminder.getUserId());

		ReminderNotification notification = new ReminderNotification(
				recipient.email(),
				recipient.name(),
				reminder.getTitle(),
				reminder.getDescription(),
				reminder.getScheduledTime());

		try {
			notificationSender.send(notification);
		}
		catch (PermanentNotificationException ex) {
			// Retrying cannot help, so the retry policy is not even consulted.
			deadLetter(job, reminder, describe(ex), now);
			return;
		}
		catch (RuntimeException ex) {
			// TransientNotificationException and anything unclassified. See the class docs for why
			// an unknown error is retried rather than dropped.
			retryOrDeadLetter(job, reminder, describe(ex), now);
			return;
		}

		// Success. Both writes are in this transaction, so the job and its reminder can never
		// disagree about whether the notification was delivered.
		job.markCompleted(now);
		reminder.markSent();
		reminderJobRepository.save(job);
		reminderRepository.save(reminder);

		log.info("Job {} completed on attempt {}: reminder {} sent to {}",
				jobId, job.getAttemptCount(), reminder.getId(), recipient.email());

		// Stage 8: announce the delivery. Listeners are AFTER_COMMIT, so they only run once the
		// COMPLETED/SENT state above is durable. If this commit fails the event is discarded, and
		// recovery retries the job and publishes again on the attempt that succeeds.
		eventPublisher.publishEvent(new ReminderSentEvent(
				reminder.getId(),
				job.getId(),
				recipient.id(),
				recipient.email(),
				reminder.getTitle(),
				job.getAttemptCount(),
				now));
	}

	/**
	 * Stage 7 — Returns jobs stranded in PROCESSING to the queue, or to the dead letter queue.
	 *
	 * <p>A job is "stuck" when it was claimed longer ago than {@code processingTimeout} and is still
	 * PROCESSING. The worker that claimed it almost certainly died after the claim committed: a
	 * crash, an OOM kill, a redeploy. Each stuck job is treated exactly like a transient failure —
	 * requeued with backoff if it has attempts left, dead-lettered otherwise. Because the attempt
	 * was counted at claim time, a job that kills the worker every time cannot loop forever; it
	 * reaches {@code maxAttempts} and is parked for a human.
	 *
	 * <p>The timeout is a genuine trade-off with no clean answer. Too short, and a send that is
	 * merely slow gets reclaimed while it is still running, and the user receives two
	 * notifications — the at-least-once guarantee showing its teeth. Too long, and a genuinely
	 * crashed job waits that long before anyone retries it. {@link #processJob} limits the overlap
	 * by refusing to send for a job that is no longer PROCESSING, but it cannot eliminate it.
	 *
	 * @param processingTimeout how long a claim may last before it is presumed abandoned
	 * @return number of jobs recovered
	 */
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public int recoverStuckJobs(Instant now, Duration processingTimeout, int batchSize) {
		Objects.requireNonNull(now, "now is required");
		Objects.requireNonNull(processingTimeout, "processingTimeout is required");

		List<ReminderJob> stuck = reminderJobRepository.lockStuckJobs(now.minus(processingTimeout), batchSize);
		for (ReminderJob job : stuck) {
			String error = "Processing timed out: no result within %s of claim at %s"
					.formatted(processingTimeout, job.getStartedAt());
			Reminder reminder = reminderRepository.findById(job.getReminderId())
					.orElseThrow(() -> new IllegalStateException("Reminder not found: " + job.getReminderId()));
			retryOrDeadLetter(job, reminder, error, now);
		}

		if (!stuck.isEmpty()) {
			log.warn("Recovered {} job(s) stuck in PROCESSING for longer than {}", stuck.size(), processingTimeout);
		}
		return stuck.size();
	}

	/**
	 * Applies the {@link RetryPolicy} to a transient failure.
	 *
	 * <p>The policy is asked, never second-guessed: "may this retry?" and "how long should it
	 * wait?". Keeping those two questions in a pure object is why the retry schedule can be tested
	 * without a database, and why changing from exponential to linear backoff touches one method in
	 * the domain rather than this service.
	 *
	 * <p>With the defaults, a job that has just failed its 1st attempt waits 30s, after the 2nd it
	 * waits 60s, and after the 3rd it has no attempts left and is dead-lettered.
	 */
	private void retryOrDeadLetter(ReminderJob job, Reminder reminder, String error, Instant now) {
		int attempts = job.getAttemptCount();
		if (!retryPolicy.canRetry(attempts)) {
			deadLetter(job, reminder, "Gave up after %d attempt(s). Last error: %s".formatted(attempts, error), now);
			return;
		}

		Duration backoff = retryPolicy.backoffAfter(attempts);
		Instant retryAt = now.plus(backoff);
		job.scheduleRetry(error, retryAt, now);
		reminderJobRepository.save(job);

		// WARN, not ERROR: a scheduled retry is the system working as designed. Logging it as an
		// error trains people to ignore errors.
		log.warn("Job {} attempt {}/{} failed: {}. Retrying in {} (at {})",
				job.getId(), attempts, retryPolicy.maxAttempts(), error, backoff, retryAt);
	}

	/**
	 * Moves the job to the dead letter queue and marks the reminder FAILED.
	 *
	 * <p>Updating the reminder matters for a reason that has nothing to do with the queue: without
	 * it, {@code GET /reminders/{id}} would report PROCESSING forever, and the user would be told
	 * their reminder is on its way when the system has given up on it. Internal state and the state
	 * shown to users must not be allowed to diverge.
	 */
	private void deadLetter(ReminderJob job, Reminder reminder, String error, Instant now) {
		job.markFailed(error, now);
		reminder.markFailed();
		reminderJobRepository.save(job);
		reminderRepository.save(reminder);

		// ERROR: a human should look at this. In production this line, or a metric counting FAILED
		// jobs, is what an alert fires on.
		log.error("Job {} dead-lettered after {} attempt(s); reminder {} marked FAILED: {}",
				job.getId(), job.getAttemptCount(), reminder.getId(), error);
	}

	/**
	 * Builds a compact error string: exception type plus message. The type carries real information
	 * when the message is vague or {@code null} — "Connection reset" alone does not say whether it
	 * came from the provider or the database.
	 */
	private static String describe(Throwable ex) {
		String message = ex.getMessage();
		return message == null
				? ex.getClass().getSimpleName()
				: ex.getClass().getSimpleName() + ": " + message;
	}

}
