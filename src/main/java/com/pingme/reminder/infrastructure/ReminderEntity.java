package com.pingme.reminder.infrastructure;

import com.pingme.reminder.domain.ReminderStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Stage 9 — JPA mapping of one row in {@code reminders}.
 *
 * <p>No rules, no state machine, no validation: a typed view of a table. Everything that used to
 * make this class interesting now lives in {@link com.pingme.reminder.domain.Reminder}.
 *
 * <h3>The association is gone, and that is the point</h3>
 *
 * <p>Stage 2–8 mapped the owner as:
 *
 * <pre>
 *   &#64;ManyToOne(optional = false, fetch = FetchType.LAZY)
 *   &#64;JoinColumn(name = "user_id", nullable = false, updatable = false)
 *   private User user;
 * </pre>
 *
 * <p>It is now a plain {@code Long userId}. The column, the foreign key and the index in
 * PostgreSQL are untouched — we stopped modelling the relationship in Java, not in the database.
 * What that buys:
 *
 * <ul>
 *   <li><b>No lazy proxies.</b> A {@code @ManyToOne(LAZY)} field holds a Hibernate proxy that
 *       fires a SELECT the first time it is touched, and throws if the session has closed. Half the
 *       care taken in Stages 6–8 ("stay inside the transaction", "do not put entities in events")
 *       was managing that one field.</li>
 *   <li><b>No cross-module ORM reach.</b> A {@code @ManyToOne User} let reminder-module code
 *       navigate into, and with a flush write to, the user module's table. An id cannot do
 *       that.</li>
 *   <li><b>No accidental N+1.</b> Walking a batch of fifty reminders can no longer trigger fifty
 *       user SELECTs because someone logged {@code reminder.getUser().getEmail()}.</li>
 * </ul>
 *
 * <h3>{@code EnumType.STRING}, never ORDINAL</h3>
 *
 * <p>{@code ORDINAL} stores the enum's position, so inserting a constant in the middle of
 * {@link ReminderStatus} silently reinterprets every existing row, and a database dump reads
 * {@code 2} instead of {@code SENT}. {@code STRING} also lines up with the {@code CHECK} constraint
 * in {@code V2__create_reminders_table.sql}.
 *
 * <h3>{@code updatable = false}</h3>
 *
 * <p>Every column except {@code status} is marked unmodifiable, so Hibernate leaves it out of
 * UPDATE statements. It mirrors the domain, where those fields are {@code final}: a reminder's
 * owner, title and schedule are fixed at creation, and only its progress changes.
 */
@Entity
@Table(name = "reminders")
public class ReminderEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "user_id", nullable = false, updatable = false)
	private Long userId;

	@Column(nullable = false, updatable = false)
	private String title;

	@Column(updatable = false)
	private String description;

	@Column(name = "scheduled_time", nullable = false, updatable = false)
	private Instant scheduledTime;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	private ReminderStatus status;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected ReminderEntity() {
		// Required by JPA.
	}

	ReminderEntity(
			Long id,
			Long userId,
			String title,
			String description,
			Instant scheduledTime,
			ReminderStatus status,
			Instant createdAt) {
		this.id = id;
		this.userId = userId;
		this.title = title;
		this.description = description;
		this.scheduledTime = scheduledTime;
		this.status = status;
		this.createdAt = createdAt;
	}

	public Long getId() {
		return id;
	}

	Long getUserId() {
		return userId;
	}

	String getTitle() {
		return title;
	}

	String getDescription() {
		return description;
	}

	Instant getScheduledTime() {
		return scheduledTime;
	}

	ReminderStatus getStatus() {
		return status;
	}

	Instant getCreatedAt() {
		return createdAt;
	}

	/**
	 * The one mutable column, written only by {@link ReminderMapper#applyChanges}. Package-private
	 * so the mapper is the only thing that can call it: changing a status is a domain decision that
	 * must have gone through {@code Reminder}'s state machine first.
	 */
	void setStatus(ReminderStatus status) {
		this.status = status;
	}

}
