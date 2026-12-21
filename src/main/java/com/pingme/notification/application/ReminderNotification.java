package com.pingme.notification.application;

import java.time.Instant;

/**
 * Stage 6/9 — The payload a {@link NotificationSender} is given: everything needed to deliver one
 * reminder, and nothing else.
 *
 * <p>Five fields, chosen by the <em>consumer</em> of the data, not by whatever the producer happens
 * to have lying around. That direction is what makes this a contract rather than a dump: an adapter
 * author can read this record and know exactly what they will be handed.
 *
 * <h3>Why not pass the reminder itself?</h3>
 *
 * <p>In Stage 6 the reason was defensive: {@code Reminder} was a JPA entity, and handing one to an
 * adapter risked lazy loads and detached-entity errors. Stage 9 removed that hazard, and the record
 * still earns its place for better reasons:
 *
 * <ul>
 *   <li><b>It is the dependency boundary.</b> If the sender took a {@code Reminder}, the
 *       notification module would depend on the reminder module's domain, and a change to a
 *       reminder's internals would ripple into every delivery adapter. Instead both sides depend on
 *       this flat record, which neither of them owns the shape of alone.</li>
 *   <li><b>It states the minimum.</b> An adapter cannot reach for {@code reminder.getStatus()} or
 *       {@code getId()} and quietly start making decisions that belong to the reminder module.</li>
 *   <li><b>It is the obvious seam for reuse.</b> A welcome email or a password reset would use the
 *       same port with a different payload type; nothing about the port assumes reminders.</li>
 * </ul>
 *
 * <p>Same idea as a response DTO at the HTTP edge: translate internal state into exactly the shape
 * the consumer needs, and hide the rest.
 */
public record ReminderNotification(
		String recipientEmail,
		String recipientName,
		String title,
		String description,
		Instant scheduledTime) {
}
