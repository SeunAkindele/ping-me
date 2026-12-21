package com.pingme.reminder.infrastructure;

import com.pingme.reminder.domain.Reminder;
import com.pingme.reminder.domain.ReminderRepository;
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
 * Stage 9 — The adapter that satisfies {@link ReminderRepository}.
 *
 * <p>It merges what used to be two classes: the Spring Data {@code ReminderRepository} and the
 * hand-written {@code ReminderClaimRepository}. From the domain's point of view there was only ever
 * one capability — "store and retrieve reminders, and let me claim due ones exclusively" — and the
 * split existed purely because one half fitted Spring Data's DSL and the other did not. That is an
 * infrastructure concern, so it is settled inside infrastructure.
 *
 * <p>The class holds both tools and uses whichever fits: {@link ReminderJpaRepository} for CRUD,
 * an {@link EntityManager} for the one query that needs raw SQL.
 */
@Repository
public class ReminderRepositoryAdapter implements ReminderRepository {

	private final ReminderJpaRepository jpaRepository;
	private final EntityManager entityManager;

	ReminderRepositoryAdapter(ReminderJpaRepository jpaRepository, EntityManager entityManager) {
		this.jpaRepository = jpaRepository;
		this.entityManager = entityManager;
	}

	/**
	 * Inserts a new reminder, or applies the changed status of an existing one.
	 *
	 * <p>The {@code id == null} test is how the adapter tells the two apart. For an update it loads
	 * the managed entity and copies the change onto it ({@link ReminderMapper#applyChanges}) rather
	 * than calling {@code save(detachedEntity)}. That matters: {@code save} on a detached entity
	 * with an id triggers a Hibernate {@code merge}, which would overwrite <em>every</em> column
	 * from the object it is handed — including any field another transaction had changed in the
	 * meantime. Loading and copying one field is both narrower and cheaper.
	 *
	 * <p>{@code findById} here is almost always free. The caller is inside the transaction that just
	 * locked and read this row, so the entity is already in the persistence context (the
	 * first-level cache) and Hibernate returns it without touching the database.
	 *
	 * <p><b>Why {@code @Transactional} is on this method.</b> The load and the copy must share one
	 * persistence context, or the entity returned by {@code findById} is detached the moment that
	 * call's own transaction ends — and a change copied onto a detached object is silently lost.
	 * {@code REQUIRED} (the default) joins the caller's transaction when there is one, which is the
	 * normal case for the scheduler and worker, and opens one when there is not, which is what makes
	 * a bare {@code save(...)} from a test or an admin script behave correctly rather than quietly
	 * doing nothing.
	 */
	@Override
	@Transactional
	public Reminder save(Reminder reminder) {
		if (reminder.getId() == null) {
			return ReminderMapper.toDomain(jpaRepository.save(ReminderMapper.toNewEntity(reminder)));
		}
		ReminderEntity managed = jpaRepository.findById(reminder.getId())
				.orElseThrow(() -> new IllegalStateException("Reminder no longer exists: " + reminder.getId()));
		return ReminderMapper.toDomain(ReminderMapper.applyChanges(reminder, managed));
	}

	@Override
	public Optional<Reminder> findById(Long id) {
		return jpaRepository.findById(id).map(ReminderMapper::toDomain);
	}

	@Override
	public List<Reminder> findAll() {
		return jpaRepository.findAll().stream().map(ReminderMapper::toDomain).toList();
	}

	@Override
	public List<Reminder> findByUserId(Long userId) {
		return jpaRepository.findByUserId(userId).stream().map(ReminderMapper::toDomain).toList();
	}

	/**
	 * Deletes by id rather than by entity, so no row has to be loaded first.
	 *
	 * <p>PostgreSQL cascades to {@code reminder_jobs} (see
	 * {@code V6__cascade_delete_reminder_jobs.sql}): one statement, one transaction, and the rule
	 * holds for a {@code psql} session or a future admin tool just as much as for this application.
	 */
	@Override
	public void delete(Reminder reminder) {
		jpaRepository.deleteById(Objects.requireNonNull(reminder.getId(), "cannot delete an unsaved reminder"));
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
	 * Stage 5/9 — Keeps the port's exclusivity promise with {@code FOR UPDATE SKIP LOCKED}.
	 *
	 * <p>This is the mechanism the domain deliberately did not specify. Two schedulers — two ticks,
	 * or two application instances — that both {@code SELECT} pending rows and then {@code UPDATE}
	 * them each believe they own the same reminder, and the user is reminded twice. That is the
	 * duplicate-processing bug, and {@code SKIP LOCKED} is what closes it:
	 *
	 * <pre>
	 *   Plain SELECT:
	 *     S1: SELECT ... WHERE status = 'PENDING'   → sees reminder #7
	 *     S2: SELECT ... WHERE status = 'PENDING'   → sees reminder #7 too
	 *     both UPDATE it → two jobs, two notifications
	 *
	 *   FOR UPDATE SKIP LOCKED:
	 *     S1: locks #7 and returns it
	 *     S2: skips #7 because it is locked, takes #8 instead
	 * </pre>
	 *
	 * <p>Why {@code SKIP LOCKED} rather than plain {@code FOR UPDATE}: plain {@code FOR UPDATE}
	 * would make S2 <em>wait</em> for S1 to commit, and then — under {@code READ COMMITTED} — it
	 * would re-read the row, see PROCESSING, and skip it anyway. Correct, but it serialises the
	 * schedulers. {@code SKIP LOCKED} lets them work in parallel on disjoint sets of rows, which is
	 * exactly what a queue consumer wants.
	 *
	 * <p>Locks last until the surrounding transaction ends, hence the guard: called without one,
	 * each lock would be released immediately and the exclusivity would be a fiction. Failing loudly
	 * beats a race that only shows up under load.
	 *
	 * <h3>The two-step query</h3>
	 *
	 * <ol>
	 *   <li><b>Native SQL to lock ids.</b> JPQL cannot express {@code SKIP LOCKED} — Hibernate's
	 *       {@code LockModeType.PESSIMISTIC_WRITE} gets you {@code FOR UPDATE} and no more — so this
	 *       half is hand-written.</li>
	 *   <li><b>JPQL to load entities for those ids.</b> The rows are already locked, so this is a
	 *       plain read. It returns <em>managed</em> entities, which is what later
	 *       {@link #save(Reminder)} calls rely on.</li>
	 * </ol>
	 *
	 * <p>{@code ORDER BY scheduled_time, id} does two jobs: oldest-due work drains first, and the
	 * stable order means two transactions that do contend take their locks in the same sequence,
	 * which is what prevents a deadlock. An {@code IN} query gives no ordering guarantee, so step 2
	 * restores it in Java.
	 *
	 * <p>The predicate mirrors {@link Reminder#isDue(Instant)} — pending and due. The duplication is
	 * intentional and asymmetric: SQL filters for speed using the partial index from
	 * {@code V3__index_pending_reminders.sql}, and the domain re-checks in Java after the lock in
	 * case the two ever drift apart.
	 */
	@Override
	public List<Reminder> lockDueReminders(Instant now, int limit) {
		if (!TransactionSynchronizationManager.isActualTransactionActive()) {
			throw new IllegalStateException("lockDueReminders must run inside a transaction");
		}
		Objects.requireNonNull(now, "now is required");
		if (limit < 1) {
			throw new IllegalArgumentException("limit must be at least 1");
		}

		@SuppressWarnings("unchecked")
		List<Number> rawIds = entityManager.createNativeQuery("""
				SELECT id
				FROM reminders
				WHERE status = 'PENDING'
				  AND scheduled_time <= :now
				ORDER BY scheduled_time, id
				LIMIT :limit
				FOR UPDATE SKIP LOCKED
				""")
				.setParameter("now", now)
				.setParameter("limit", limit)
				.getResultList();

		if (rawIds.isEmpty()) {
			return List.of();
		}

		List<Long> ids = rawIds.stream().map(Number::longValue).toList();
		List<ReminderEntity> entities = entityManager.createQuery("""
				SELECT r
				FROM ReminderEntity r
				WHERE r.id IN :ids
				""", ReminderEntity.class)
				.setParameter("ids", ids)
				.getResultList();

		Map<Long, ReminderEntity> byId = entities.stream()
				.collect(Collectors.toMap(ReminderEntity::getId, Function.identity()));
		return ids.stream()
				.map(byId::get)
				.filter(Objects::nonNull)
				.map(ReminderMapper::toDomain)
				.toList();
	}

}
