package com.pingme.reminder.infrastructure;

import com.pingme.reminder.domain.ReminderJob;
import com.pingme.reminder.domain.ReminderJobRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Stage 9 — The adapter that satisfies {@link ReminderJobRepository}: the queue, implemented on
 * PostgreSQL.
 *
 * <p>Everything specific to "the queue is a table" is in this one class. The three claim queries
 * below are the consumer side of the queue; {@link ReminderRepositoryAdapter#lockDueReminders} is
 * the producer side. Same locking technique, different table, and both for the same reason: without
 * exclusive claims, two workers deliver the same notification twice.
 *
 * <p>This is where the Stage 11 upgrade would land. Swapping the table for RabbitMQ or SQS means
 * writing a second class that implements the same port — {@code lockQueuedJobs} becomes
 * {@code basicGet} with a prefetch, {@code lockStuckJobs} disappears because the broker's
 * visibility timeout already does it — and {@code ReminderJobService} does not change by a single
 * line. That is the test of whether a port was drawn in the right place.
 *
 * <h3>What the JOIN FETCH removal cost</h3>
 *
 * <p>Stage 6 had {@code findByIdWithReminderAndUser}: one query that loaded job, reminder and user
 * together. It is gone, because the associations it traversed are gone. {@code ReminderJobService}
 * now makes three explicit calls — job, reminder, recipient — so processing a job costs three round
 * trips instead of one.
 *
 * <p>Worth being straight about this: it is a genuine regression in query count, accepted in
 * exchange for a module boundary (the reminder module can no longer read the {@code users} table)
 * and no lazy-loading traps. It is also not the bottleneck — each job already makes a network call
 * to a notification provider, which dwarfs two extra indexed primary-key lookups.
 *
 * <p>If it ever did matter, the fix is a <b>read-model query</b>, not a return to associations: add
 * a port that returns a flat projection built by one hand-written join, and implement it here. The
 * domain would stay unaware either way, which is the point of having the seam.
 */
@Repository
public class ReminderJobRepositoryAdapter implements ReminderJobRepository {

	private final ReminderJobJpaRepository jpaRepository;
	private final EntityManager entityManager;

	ReminderJobRepositoryAdapter(ReminderJobJpaRepository jpaRepository, EntityManager entityManager) {
		this.jpaRepository = jpaRepository;
		this.entityManager = entityManager;
	}

	/**
	 * Enqueues a new job, or records the outcome of an attempt on an existing one.
	 *
	 * <p>Same insert-or-copy shape as {@link ReminderRepositoryAdapter#save}: for an existing job it
	 * loads the managed entity (a persistence-context hit — the job was just locked in this same
	 * transaction, so no SELECT is issued) and copies the six mutable fields onto it, instead of
	 * merging a detached object and overwriting every column.
	 *
	 * <p>{@code @Transactional} for the same reason as {@link ReminderRepositoryAdapter#save}: the
	 * load and the copy have to share one persistence context, or the copy lands on a detached
	 * entity and vanishes.
	 */
	@Override
	@Transactional
	public ReminderJob save(ReminderJob job) {
		if (job.getId() == null) {
			return ReminderJobMapper.toDomain(jpaRepository.save(ReminderJobMapper.toNewEntity(job)));
		}
		ReminderJobEntity managed = jpaRepository.findById(job.getId())
				.orElseThrow(() -> new IllegalStateException("Job no longer exists: " + job.getId()));
		return ReminderJobMapper.toDomain(ReminderJobMapper.applyChanges(job, managed));
	}

	@Override
	public Optional<ReminderJob> findById(Long id) {
		return jpaRepository.findById(id).map(ReminderJobMapper::toDomain);
	}

	@Override
	public long count() {
		return jpaRepository.count();
	}

	@Override
	public void deleteAll() {
		jpaRepository.deleteAll();
	}

	/**
	 * Stage 6/7/9 — Consumer claim: locks QUEUED jobs that are eligible now.
	 *
	 * <pre>
	 *   Without locking:
	 *     W1: SELECT ... WHERE status = 'QUEUED'  →  sees job #7
	 *     W2: SELECT ... WHERE status = 'QUEUED'  →  sees job #7 too
	 *     W1: UPDATE SET status = 'PROCESSING'    →  takes job #7
	 *     W2: UPDATE SET status = 'PROCESSING'    →  also takes job #7 → the user is emailed twice
	 *
	 *   With FOR UPDATE SKIP LOCKED:
	 *     W1: locks job #7, returns it
	 *     W2: skips #7, takes #8
	 * </pre>
	 *
	 * <p>{@code next_attempt_at <= :now} is the predicate that implements delayed retry. A job
	 * serving out its backoff is still QUEUED and still visible in the table — it is simply filtered
	 * out of this query until its time arrives. No retry thread, no in-memory timer, no
	 * {@code Thread.sleep}: the schedule is a column, so it survives a restart and any instance can
	 * perform the retry.
	 *
	 * <p>Covered by the partial index {@code idx_reminder_jobs_queued} from
	 * {@code V5__add_retry_columns_to_reminder_jobs.sql}, which indexes only QUEUED rows, so
	 * completed and dead-lettered history never slows the claim down.
	 */
	@Override
	public List<ReminderJob> lockQueuedJobs(Instant now, int limit) {
		Objects.requireNonNull(now, "now is required");
		requireTransactionAndLimit(limit);

		@SuppressWarnings("unchecked")
		List<Number> rawIds = entityManager.createNativeQuery("""
				SELECT id
				FROM reminder_jobs
				WHERE status = 'QUEUED'
				  AND next_attempt_at <= :now
				ORDER BY next_attempt_at, id
				LIMIT :limit
				FOR UPDATE SKIP LOCKED
				""")
				.setParameter("now", now)
				.setParameter("limit", limit)
				.getResultList();

		return loadInOrder(rawIds);
	}

	/**
	 * Stage 7/9 — Recovery claim: locks jobs that have been PROCESSING for too long.
	 *
	 * <p>A job stays in PROCESSING past its lease only if the worker holding it died — a crash, an
	 * OOM kill, a redeploy mid-send. {@code SKIP LOCKED} earns its keep twice here: a job whose
	 * processing transaction is genuinely still open holds its row lock, so recovery skips it rather
	 * than blocking on it or stealing live work.
	 *
	 * <p>Covered by {@code idx_reminder_jobs_processing}, a partial index on PROCESSING rows only —
	 * normally a handful at any moment, so this scan is tiny even with millions of finished jobs.
	 */
	@Override
	public List<ReminderJob> lockStuckJobs(Instant claimedBefore, int limit) {
		Objects.requireNonNull(claimedBefore, "claimedBefore is required");
		requireTransactionAndLimit(limit);

		@SuppressWarnings("unchecked")
		List<Number> rawIds = entityManager.createNativeQuery("""
				SELECT id
				FROM reminder_jobs
				WHERE status = 'PROCESSING'
				  AND started_at < :claimedBefore
				ORDER BY started_at, id
				LIMIT :limit
				FOR UPDATE SKIP LOCKED
				""")
				.setParameter("claimedBefore", claimedBefore)
				.setParameter("limit", limit)
				.getResultList();

		return loadInOrder(rawIds);
	}

	/**
	 * A row lock lives and dies with its transaction, so a claim outside one would release every
	 * lock immediately and hand the same jobs to the next caller. Failing loudly here beats a race
	 * that only appears under load.
	 */
	private static void requireTransactionAndLimit(int limit) {
		if (!TransactionSynchronizationManager.isActualTransactionActive()) {
			throw new IllegalStateException("Job claim queries must run inside a transaction");
		}
		if (limit < 1) {
			throw new IllegalArgumentException("limit must be at least 1");
		}
	}

	/**
	 * Step two of the two-step claim: load entities for the locked ids and restore the native
	 * query's ordering, which an {@code IN} query does not preserve.
	 *
	 * <p>The entities come back <em>managed</em>, which is what makes a later {@link #save} a
	 * persistence-context hit rather than an extra SELECT.
	 */
	private List<ReminderJob> loadInOrder(List<Number> rawIds) {
		if (rawIds.isEmpty()) {
			return List.of();
		}

		List<Long> ids = rawIds.stream().map(Number::longValue).toList();
		List<ReminderJobEntity> entities = entityManager.createQuery("""
				SELECT j
				FROM ReminderJobEntity j
				WHERE j.id IN :ids
				""", ReminderJobEntity.class)
				.setParameter("ids", ids)
				.getResultList();

		Map<Long, ReminderJobEntity> byId = entities.stream()
				.collect(Collectors.toMap(ReminderJobEntity::getId, Function.identity()));
		return ids.stream()
				.map(byId::get)
				.filter(Objects::nonNull)
				.map(ReminderJobMapper::toDomain)
				.toList();
	}

}
