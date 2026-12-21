package com.pingme.reminder.application;

import com.pingme.reminder.domain.Reminder;
import com.pingme.reminder.domain.ReminderJob;
import com.pingme.reminder.domain.ReminderJobRepository;
import com.pingme.reminder.domain.ReminderRepository;
import com.pingme.reminder.domain.ReminderStatus;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stage 5/6 — The <b>producer</b>: claims due reminders and enqueues jobs for the worker.
 *
 * <p>Called once per tick by {@code ReminderScheduler}. In one transaction it:
 *
 * <ol>
 *   <li>moves due reminders from {@link ReminderStatus#PENDING} to
 *       {@link ReminderStatus#PROCESSING}, and</li>
 *   <li>creates a QUEUED {@link ReminderJob} for each one.</li>
 * </ol>
 *
 * <p>Both in the same transaction so they commit or roll back together. A reminder can never end up
 * PROCESSING with no job to deliver it — which would be a reminder that is permanently in flight
 * and never arrives, the worst kind of bug because nothing errors.
 *
 * <h3>Why the scheduler does not send notifications itself</h3>
 *
 * <p>The scheduler's job is to <em>decide what is due</em>. That is an index scan — milliseconds,
 * even with millions of rows. Sending a notification is network I/O: slow, and it fails. If the
 * scheduler also sent:
 *
 * <ul>
 *   <li>A slow email provider would stall the scan for every user.</li>
 *   <li>A failed send would hold row locks, delaying the next batch.</li>
 *   <li>Sending could not be scaled independently of scanning.</li>
 * </ul>
 *
 * <p>Writing a row into the queue instead lets the scheduler finish instantly and hands the slow,
 * failure-prone part to a component built for it. This producer/consumer separation is the idea
 * behind every real queue system — RabbitMQ, SQS, Kafka — and it is worth noticing that it is
 * fundamentally an architectural decision, not a technology one. We get it here with a table.
 *
 * <h3>Isolation level</h3>
 *
 * <p>{@code READ_COMMITTED} on purpose. The claim must see another scheduler's <em>committed</em>
 * status change; a {@code REPEATABLE READ} snapshot would keep showing those rows as pending and
 * produce duplicate claims. The right isolation level is part of the design here, not a default to
 * accept.
 */
@Service
public class ReminderClaimService {

	private static final Logger log = LoggerFactory.getLogger(ReminderClaimService.class);

	private final ReminderRepository reminderRepository;
	private final ReminderJobRepository reminderJobRepository;

	/**
	 * Stage 9 change: both dependencies are domain ports. There were previously four repository
	 * beans across two classes ({@code ReminderClaimRepository} for the locking query,
	 * {@code ReminderJobRepository} for the insert); the port merge put the locking query where it
	 * belongs — behind the same interface as the rest of reminder persistence.
	 */
	public ReminderClaimService(
			ReminderRepository reminderRepository,
			ReminderJobRepository reminderJobRepository) {
		this.reminderRepository = reminderRepository;
		this.reminderJobRepository = reminderJobRepository;
	}

	/**
	 * Claims due reminders and enqueues a job for each.
	 *
	 * <p>One transaction:
	 * <ol>
	 *   <li>Lock PENDING reminders where {@code scheduled_time <= now}. The port guarantees
	 *       exclusivity; the adapter achieves it with {@code FOR UPDATE SKIP LOCKED}.</li>
	 *   <li>Mark each PROCESSING and save it, so the next tick skips it.</li>
	 *   <li>Insert a QUEUED job, so the worker knows there is something to send.</li>
	 * </ol>
	 *
	 * <p>If the transaction rolls back, the reminders stay PENDING and the next tick retries. No job
	 * is orphaned, because nothing was committed.
	 *
	 * <p>The {@code isDue} re-check is defence in depth. The SQL already filtered on status and
	 * time; this asks the domain the same question after the row is locked, so that if the query and
	 * the rule ever drift apart, the <em>rule</em> wins. The duplication is deliberate: the query
	 * exists for speed, the domain check for correctness.
	 *
	 * <p><b>Stage 9: note the two {@code save} calls.</b> With JPA entities, {@code markProcessing()}
	 * was enough — Hibernate's dirty checking wrote it at flush time. A framework-free domain object
	 * is managed by nothing, so the write has to be stated. More typing, in exchange for a database
	 * write that is visible in the code rather than implied by a commit.
	 *
	 * @param now       current time, passed in rather than read here so tests can control the clock
	 * @param batchSize maximum reminders to claim in one tick, so a backlog cannot lock the whole
	 *                  table in a single transaction
	 * @return how many reminders were claimed and enqueued
	 */
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public int claimDueReminders(Instant now, int batchSize) {
		Objects.requireNonNull(now, "now is required");
		if (batchSize < 1) {
			throw new IllegalArgumentException("batchSize must be at least 1");
		}

		List<Reminder> due = reminderRepository.lockDueReminders(now, batchSize);
		int claimed = 0;
		for (Reminder reminder : due) {
			if (!reminder.isDue(now)) {
				continue;
			}

			// Stage 5: mark the reminder so the next scheduler tick skips it.
			reminder.markProcessing();
			reminderRepository.save(reminder);

			// Stage 6: enqueue work for the worker. The job starts QUEUED — a message sitting in
			// the queue. The worker will claim it, send, and mark it COMPLETED.
			reminderJobRepository.save(ReminderJob.create(reminder));

			claimed++;
		}

		if (claimed > 0) {
			log.info("Claimed {} due reminder(s): marked PROCESSING and enqueued jobs", claimed);
		}
		else {
			log.debug("No due reminders to claim at {}", now);
		}
		return claimed;
	}

}
