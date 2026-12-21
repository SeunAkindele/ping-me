package com.pingme.reminder.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Stage 9 — The persistence <b>port</b> for {@link ReminderJob}: the queue, as the domain sees it.
 *
 * <p>Three of these methods are the queue's API, and reading them together is the clearest summary
 * of how a queue actually works:
 *
 * <pre>
 *   save(job)                       enqueue, or record the outcome of an attempt
 *   lockQueuedJobs(now, limit)      consume: take work nobody else is holding
 *   lockStuckJobs(cutoff, limit)    recover: reclaim work whose consumer died
 * </pre>
 *
 * <p>Every broker offers the same three operations under different names. RabbitMQ calls the second
 * "prefetch and ack" and the third "redelivery on channel close"; SQS calls them "receive message"
 * and "visibility timeout". Naming them in a port makes the point that PostgreSQL is an
 * implementation choice here, not the architecture. When this project eventually moves to RabbitMQ
 * (Stage 11 and beyond), it is a new adapter behind this interface, and
 * {@code ReminderJobService} does not change.
 */
public interface ReminderJobRepository {

	/**
	 * Inserts a new job or persists the outcome of an attempt, returning the stored state.
	 *
	 * <p>As with {@code ReminderRepository.save}, this is mandatory after every mutation now that
	 * the domain is framework-free: {@code markCompleted} / {@code scheduleRetry} /
	 * {@code markFailed} change an object in memory and nothing else.
	 */
	ReminderJob save(ReminderJob job);

	Optional<ReminderJob> findById(Long id);

	long count();

	/** Bulk housekeeping for tests and administrative tooling. */
	void deleteAll();

	/**
	 * Claims up to {@code limit} QUEUED jobs that are eligible at {@code now}, exclusively for the
	 * caller's unit of work.
	 *
	 * <p>Contract:
	 *
	 * <ul>
	 *   <li>A job handed to one caller is not handed to any concurrent caller, and a concurrent
	 *       caller is not blocked — it gets the next free jobs instead.</li>
	 *   <li>A job whose {@code nextAttemptAt} is still in the future is <b>not</b> returned. That
	 *       single rule is the whole of delayed retry: a backing-off job sits in the queue,
	 *       visible in the table, invisible to workers.</li>
	 *   <li>Earliest-eligible first, in a stable order, so the oldest work drains first.</li>
	 *   <li>The claim lasts until the caller's unit of work ends; the caller must be in a
	 *       transaction.</li>
	 * </ul>
	 */
	List<ReminderJob> lockQueuedJobs(Instant now, int limit);

	/**
	 * Claims up to {@code limit} jobs that have been PROCESSING since before {@code claimedBefore},
	 * on the same exclusive terms.
	 *
	 * <p>A job only sits in PROCESSING that long if the worker holding it died: a crash, an OOM
	 * kill, a redeploy mid-send, a lost database connection after the claim committed. Without this
	 * query those jobs are stranded forever and their reminders are never delivered — a queue with
	 * no recovery path quietly loses work every time a process restarts.
	 *
	 * @param claimedBefore cutoff; a job whose {@code startedAt} is earlier is presumed abandoned
	 */
	List<ReminderJob> lockStuckJobs(Instant claimedBefore, int limit);

}
