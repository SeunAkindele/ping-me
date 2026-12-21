package com.pingme.reminder.infrastructure;

import com.pingme.reminder.domain.Reminder;

/**
 * Stage 9 — Translates between {@link Reminder} (domain) and {@link ReminderEntity} (table row).
 *
 * <p>Three directions, and the third is the one worth studying.
 *
 * <ol>
 *   <li>{@link #toDomain} — row → domain, validating as it rebuilds.</li>
 *   <li>{@link #toNewEntity} — domain → a new row, for inserts.</li>
 *   <li>{@link #applyChanges} — domain → an <em>existing</em> managed row, for updates.</li>
 * </ol>
 *
 * <h3>Why {@code applyChanges} exists at all</h3>
 *
 * <p>This method is where Stage 9's one real cost becomes concrete. While {@code Reminder} was a
 * JPA entity, mutating it was enough: it was <b>managed</b> by the Hibernate session, which compared
 * it against a loaded snapshot at flush time and generated the UPDATE itself. That is dirty
 * checking, and it is genuinely convenient.
 *
 * <p>A framework-free domain object is managed by nothing. So an update is now three explicit
 * steps, performed by {@link ReminderRepositoryAdapter#save}:
 *
 * <pre>
 *   1. load the managed entity for this id   (a persistence-context hit inside the same
 *                                             transaction — no second SELECT)
 *   2. copy the changed field onto it        (this method)
 *   3. let the transaction flush             (Hibernate now sees a managed object that changed)
 * </pre>
 *
 * <p>Verbose compared to "just mutate the entity". In exchange, the domain object cannot be
 * accidentally persisted, cannot hold a database connection open, and cannot throw a lazy-loading
 * exception on another thread. Pick whichever trade you prefer on a given project — but pick it
 * knowingly, which is the whole reason this comment is here.
 */
final class ReminderMapper {

	private ReminderMapper() {
	}

	static Reminder toDomain(ReminderEntity entity) {
		return Reminder.restore(
				entity.getId(),
				entity.getUserId(),
				entity.getTitle(),
				entity.getDescription(),
				entity.getScheduledTime(),
				entity.getStatus(),
				entity.getCreatedAt());
	}

	static ReminderEntity toNewEntity(Reminder reminder) {
		return new ReminderEntity(
				null,
				reminder.getUserId(),
				reminder.getTitle(),
				reminder.getDescription(),
				reminder.getScheduledTime(),
				reminder.getStatus(),
				reminder.getCreatedAt());
	}

	/**
	 * Copies the mutable state of {@code reminder} onto a managed {@code entity}.
	 *
	 * <p>Only {@code status} is copied, because only {@code status} can change: every other column
	 * is {@code updatable = false} on the entity and {@code final} in the domain. Keeping this
	 * method minimal is a feature — it is a short, auditable list of what an update is allowed to
	 * touch.
	 */
	static ReminderEntity applyChanges(Reminder reminder, ReminderEntity entity) {
		entity.setStatus(reminder.getStatus());
		return entity;
	}

}
