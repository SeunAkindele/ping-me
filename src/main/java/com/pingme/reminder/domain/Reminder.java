package com.pingme.reminder.domain;

import java.time.Instant;
import java.util.Objects;

/**
 * Stage 2/9 — The reminder aggregate: plain Java, no framework.
 *
 * <p>Two things changed in Stage 9, and both are worth understanding.
 *
 * <h3>1. No JPA</h3>
 *
 * <p>The Stage 2–8 version carried {@code @Entity}, {@code @Table}, {@code @Id}, a
 * {@code @ManyToOne} and five {@code @Column}s. The mapping now lives on
 * {@code ReminderEntity} in infrastructure. The payoff is that the state machine below — the most
 * valuable logic in the project — can be exercised with {@code new} and an {@code Instant}, with no
 * container and no database.
 *
 * <h3>2. It references its owner by id</h3>
 *
 * <p>The field was {@code private User user} with a lazy {@code @ManyToOne}. It is now
 * {@code private final Long userId}. The reminder module no longer holds another module's entity.
 *
 * <p>This is the standard aggregate rule: <b>reference other aggregates by identity, never by
 * object</b>. An aggregate is the unit that is loaded, changed and saved together, and a reminder
 * and its owner are plainly not that — you change a reminder's status without touching the user.
 * What the rule prevents, concretely:
 *
 * <ul>
 *   <li>Loading a user every time a reminder is read, or an N+1 query across a batch.</li>
 *   <li>{@code LazyInitializationException} when a detached reminder is touched off-transaction.</li>
 *   <li>A write to the {@code users} table from code that lives in the reminder module.</li>
 *   <li>A hidden obstacle to splitting the modules later: an id crosses a network, an object
 *       graph does not.</li>
 * </ul>
 *
 * <p>When the delivery path needs the recipient's email, {@code ReminderJobService} asks
 * {@link com.pingme.user.application.UserDirectory} for it. One explicit lookup through a published
 * contract, instead of an implicit join through another module's table.
 *
 * <h3>Why mutation goes through methods</h3>
 *
 * <p>Every field is {@code final} except {@code status}, and the only way to change {@code status}
 * is {@link #markProcessing()}, {@link #markSent()} or {@link #markFailed()}, each of which routes
 * through {@link ReminderStatus#canTransitionTo}. There is no setter, so there is no path by which
 * a reminder reaches an impossible state. A plain {@code setStatus} would move that guarantee into
 * every caller's good intentions.
 *
 * <p>{@link #isDue(Instant)} takes the clock as a parameter instead of calling
 * {@code Instant.now()} internally. The domain stays deterministic and a test can ask "is this due
 * at 10:00?" without waiting for 10:00. Time is read once, at the edge (the scheduler or worker
 * loop), and passed inwards.
 */
public final class Reminder {

	private final Long id;
	private final Long userId;
	private final String title;
	private final String description;
	private final Instant scheduledTime;
	private final Instant createdAt;

	/** The only mutable field: a reminder's identity and schedule never change, its progress does. */
	private ReminderStatus status;

	private Reminder(
			Long id,
			Long userId,
			String title,
			String description,
			Instant scheduledTime,
			ReminderStatus status,
			Instant createdAt) {
		this.id = id;
		this.userId = Objects.requireNonNull(userId, "userId is required");
		this.title = requireTitle(title);
		this.description = normalizeDescription(description);
		this.scheduledTime = Objects.requireNonNull(scheduledTime, "scheduledTime is required");
		this.status = Objects.requireNonNull(status, "status is required");
		this.createdAt = Objects.requireNonNull(createdAt, "createdAt is required");
	}

	/**
	 * A brand-new reminder: always {@code PENDING}, no id until it is stored.
	 *
	 * <p>Starting state is not a parameter. "A new reminder is pending" is a rule, and a rule the
	 * caller can override is not a rule.
	 */
	public static Reminder create(Long userId, String title, String description, Instant scheduledTime) {
		return new Reminder(null, userId, title, description, scheduledTime, ReminderStatus.PENDING, Instant.now());
	}

	/**
	 * Rebuilds a reminder from stored state, including whatever status it had reached. Called by
	 * {@code ReminderMapper}; use cases use {@link #create} instead.
	 */
	public static Reminder restore(
			Long id,
			Long userId,
			String title,
			String description,
			Instant scheduledTime,
			ReminderStatus status,
			Instant createdAt) {
		Objects.requireNonNull(id, "id is required");
		return new Reminder(id, userId, title, description, scheduledTime, status, createdAt);
	}

	/** Claimed by the scheduler: {@code PENDING → PROCESSING}. */
	public void markProcessing() {
		transitionTo(ReminderStatus.PROCESSING);
	}

	/** Delivered: {@code PROCESSING → SENT}. Terminal. */
	public void markSent() {
		transitionTo(ReminderStatus.SENT);
	}

	/** Given up on: {@code PROCESSING → FAILED}. Terminal. */
	public void markFailed() {
		transitionTo(ReminderStatus.FAILED);
	}

	/**
	 * Is this reminder ready to be worked on at {@code now}?
	 *
	 * <p>Pending <em>and</em> due. The scheduler's SQL filters on the same two conditions for
	 * speed, and this method re-checks them in Java after the row is locked — a cheap guard in
	 * case the query and the rule ever drift apart.
	 *
	 * <p>{@code !scheduledTime.isAfter(now)} rather than {@code scheduledTime.isBefore(now)}: a
	 * reminder due at exactly this instant is due now, not next tick.
	 */
	public boolean isDue(Instant now) {
		Objects.requireNonNull(now, "now is required");
		return status == ReminderStatus.PENDING && !scheduledTime.isAfter(now);
	}

	public Long getId() {
		return id;
	}

	public Long getUserId() {
		return userId;
	}

	public String getTitle() {
		return title;
	}

	public String getDescription() {
		return description;
	}

	public Instant getScheduledTime() {
		return scheduledTime;
	}

	public ReminderStatus getStatus() {
		return status;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	private void transitionTo(ReminderStatus next) {
		if (!status.canTransitionTo(next)) {
			throw new IllegalStateException("Cannot move reminder from %s to %s".formatted(status, next));
		}
		this.status = next;
	}

	private static String requireTitle(String title) {
		if (title == null || title.isBlank()) {
			throw new IllegalArgumentException("title is required");
		}
		return title.trim();
	}

	/**
	 * Blank and absent are the same thing for a description, so both become {@code null}. Without
	 * this, {@code ""} and {@code "   "} and {@code null} would be three states meaning "none", and
	 * every reader would have to handle all three.
	 */
	private static String normalizeDescription(String description) {
		if (description == null || description.isBlank()) {
			return null;
		}
		return description.trim();
	}

	@Override
	public boolean equals(Object other) {
		if (this == other) {
			return true;
		}
		if (!(other instanceof Reminder reminder)) {
			return false;
		}
		return id != null && id.equals(reminder.id);
	}

	/** Constant: the id arrives from the database, so hashing it would break hash-based lookups. */
	@Override
	public int hashCode() {
		return getClass().hashCode();
	}

	@Override
	public String toString() {
		return "Reminder{id=%s, userId=%s, status=%s, scheduledTime=%s}".formatted(id, userId, status, scheduledTime);
	}

}
