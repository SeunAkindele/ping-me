package com.pingme.reminder.domain.event;

import java.time.Instant;
import java.util.Objects;

/**
 * Stage 8 — Domain event: "a reminder was created and committed to the database."
 *
 * <h3>What an event is</h3>
 *
 * <p>An immutable statement of a fact that <em>already happened</em>. Hence the past tense:
 * {@code ReminderCreated}, not {@code CreateReminder}. A command asks someone to do something and
 * can be refused; an event only reports, and a fact cannot be refused.
 *
 * <p>The publisher ({@code ReminderService}) does not know who is listening, how many listeners
 * exist, or what they do. Adding a reaction to "reminder created" — a confirmation message, an
 * audit row, a dashboard counter — means adding a listener, never editing the service. That is the
 * Open/Closed Principle applied across module boundaries rather than inside a class.
 *
 * <h3>Why the event carries data, not the {@code Reminder}</h3>
 *
 * <ul>
 *   <li><b>Thread safety.</b> Async listeners run on another thread after the publishing
 *       transaction has closed. In Stage 8, when {@code Reminder} was a JPA entity, passing it here
 *       risked a {@code LazyInitializationException} the moment a listener touched
 *       {@code getUser()}. Stage 9 removed that particular trap by making the domain framework-free
 *       — but the principle stands for any mutable object.</li>
 *   <li><b>Immutability.</b> An entity can change after the event is published, so two listeners
 *       could observe two different "facts". A record is a frozen snapshot.</li>
 *   <li><b>Self-contained.</b> Listeners get everything they need without querying again
 *       ("event-carried state transfer"). It is also already a JSON payload, so moving this event
 *       onto RabbitMQ or Kafka later requires no change to its shape.</li>
 * </ul>
 *
 * <p>Note {@code recipientEmail} and {@code recipientName}: user data, captured at publish time by
 * the one place that legitimately looked it up. Listeners never call the user module themselves.
 *
 * @param reminderId     database id of the new reminder
 * @param userId         owner of the reminder
 * @param recipientEmail where notifications for this reminder go
 * @param recipientName  display name of the owner
 * @param title          reminder title
 * @param scheduledTime  when the reminder is due
 * @param occurredAt     when the reminder was created — the moment the fact became true
 */
public record ReminderCreatedEvent(
		Long reminderId,
		Long userId,
		String recipientEmail,
		String recipientName,
		String title,
		Instant scheduledTime,
		Instant occurredAt) {

	/**
	 * An event missing its identity or its timing is a bug in the publisher. Failing here means the
	 * stack trace points at the publisher, rather than surfacing later inside some listener on
	 * another thread where it no longer names the culprit.
	 */
	public ReminderCreatedEvent {
		Objects.requireNonNull(reminderId, "reminderId is required");
		Objects.requireNonNull(userId, "userId is required");
		Objects.requireNonNull(scheduledTime, "scheduledTime is required");
		Objects.requireNonNull(occurredAt, "occurredAt is required");
	}

}
