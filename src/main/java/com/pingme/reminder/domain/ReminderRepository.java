package com.pingme.reminder.domain;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Stage 9 — The persistence <b>port</b> for {@link Reminder}, owned by the domain.
 *
 * <p>Before Stage 9 this was {@code extends JpaRepository<Reminder, Long>} plus a sibling class
 * {@code ReminderClaimRepository} that held an {@code EntityManager} and wrote native SQL. Two
 * repositories for one aggregate, one of them a framework interface and the other full of
 * PostgreSQL. Now there is one port, phrased in the domain's own words, and one adapter in
 * infrastructure that knows how to keep those promises.
 *
 * <h3>Reading a port</h3>
 *
 * <p>A port describes a <b>capability and its contract</b>, never a mechanism. {@link
 * #lockDueReminders} is the interesting case: the method promises exclusivity — no two callers get
 * the same reminder — without saying whether that is achieved with {@code FOR UPDATE SKIP LOCKED},
 * an advisory lock, a Redis lease or a single-threaded consumer. The domain states the requirement
 * it cannot do without; the adapter picks the cheapest correct implementation available in the
 * store it is talking to.
 *
 * <p>That is also why the method list is short. A generated {@code JpaRepository} offers around
 * sixty methods, and each one is a way for a use case to depend on persistence behaviour nobody
 * intended. These seven are the complete set of things this application does to reminders.
 */
public interface ReminderRepository {

	/**
	 * Inserts a new reminder or persists the changed status of an existing one, and returns the
	 * stored state.
	 *
	 * <p><b>Stage 9: this call is now mandatory after a mutation.</b> When {@code Reminder} was a
	 * JPA entity, Hibernate's dirty checking noticed {@code markSent()} and wrote it at flush time.
	 * A framework-free domain object is managed by nothing, so a change that is not saved is a
	 * change that never happened. More typing, and one new way to write a bug — in exchange for a
	 * database write that is visible in the code instead of implied by a commit boundary.
	 */
	Reminder save(Reminder reminder);

	Optional<Reminder> findById(Long id);

	List<Reminder> findAll();

	/** Backs the {@code ?userId=} filter on {@code GET /reminders}. */
	List<Reminder> findByUserId(Long userId);

	/**
	 * Deletes a reminder. The database cascades the delete to its jobs (see
	 * {@code V6__cascade_delete_reminder_jobs.sql}) — one statement, one transaction, enforced for
	 * every client rather than only for the ones that go through this application.
	 */
	void delete(Reminder reminder);

	long count();

	/** Bulk housekeeping for tests and administrative tooling. */
	void deleteAll();

	/**
	 * Returns up to {@code limit} reminders that are PENDING and due at {@code now}, claiming them
	 * <b>exclusively</b> for the caller's unit of work.
	 *
	 * <p>The exclusivity is the entire reason this method exists, so the contract is worth stating
	 * precisely:
	 *
	 * <ul>
	 *   <li>A reminder returned to one caller is not returned to any concurrent caller.</li>
	 *   <li>A concurrent caller is not blocked; it receives the next free reminders instead of
	 *       waiting or failing.</li>
	 *   <li>The claim lasts until the caller's unit of work ends. The caller must therefore already
	 *       be inside a transaction — the adapter rejects the call otherwise.</li>
	 *   <li>Earliest-due first, in a stable order.</li>
	 * </ul>
	 *
	 * <p>Without those guarantees two scheduler ticks — or two application instances — both read the
	 * same pending row, both mark it PROCESSING, and the user is reminded twice. This is the
	 * duplicate-processing problem, and it is a <em>domain</em> requirement, which is why it is
	 * declared here and not hidden inside the adapter.
	 */
	List<Reminder> lockDueReminders(Instant now, int limit);

}
