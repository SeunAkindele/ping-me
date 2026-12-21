package com.pingme.reminder.domain;

/**
 * Stage 2 — Lifecycle of a reminder, stored as a string in {@code reminders.status}.
 *
 * <pre>
 *   PENDING ──claimed by scheduler──▶ PROCESSING ──delivered──▶ SENT
 *                                          └──────────────────▶ FAILED
 * </pre>
 *
 * <p>Stored as a name rather than an ordinal. An ordinal is a trap: inserting a new constant in
 * the middle silently reinterprets every existing row, and {@code 2} in a database dump tells a
 * person nothing. The {@code CHECK} constraint in {@code V2__create_reminders_table.sql} pins the
 * same four names at the database level.
 *
 * <p>Stage 9 — This enum is domain code, so it carries no {@code @Enumerated}: how the value is
 * persisted is stated on {@code ReminderEntity} in infrastructure.
 */
public enum ReminderStatus {

	PENDING,
	PROCESSING,
	SENT,
	FAILED;

	/**
	 * The state machine, expressed once, in the domain.
	 *
	 * <p>Having this here rather than scattered through services means an illegal change — a SENT
	 * reminder being claimed again, a FAILED one marked sent — throws in Java before any SQL is
	 * generated. The database's {@code CHECK} constraint validates the <em>set</em> of values; only
	 * this method validates the <em>transitions</em> between them.
	 *
	 * <p>{@code SENT} and {@code FAILED} are terminal. Nothing resurrects a finished reminder
	 * automatically; replaying one would be a deliberate, separately named operation.
	 */
	public boolean canTransitionTo(ReminderStatus next) {
		return switch (this) {
			case PENDING -> next == PROCESSING;
			case PROCESSING -> next == SENT || next == FAILED;
			case SENT, FAILED -> false;
		};
	}

}
