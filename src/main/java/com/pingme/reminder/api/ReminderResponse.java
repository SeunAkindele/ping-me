package com.pingme.reminder.api;

import com.pingme.reminder.domain.Reminder;
import com.pingme.reminder.domain.ReminderStatus;
import java.time.Instant;

/**
 * Outbound contract for reminder resources.
 *
 * <p>{@link #from(Reminder)} is the projection domain → wire. It is a static factory on the DTO
 * rather than a method on {@code Reminder}, because the domain must not know that HTTP exists —
 * a {@code toResponse()} method on the entity would put the arrow the wrong way round.
 *
 * <p>{@code userId} rather than a nested user object. Stage 9 made the domain hold an id, and the
 * API shape follows: a client that wants the owner's details calls the users endpoint. Embedding
 * them here would make every reminder read a join, and would quietly turn two modules into one
 * response contract.
 */
public record ReminderResponse(
		Long id,
		Long userId,
		String title,
		String description,
		Instant scheduledTime,
		ReminderStatus status,
		Instant createdAt) {

	public static ReminderResponse from(Reminder reminder) {
		return new ReminderResponse(
				reminder.getId(),
				reminder.getUserId(),
				reminder.getTitle(),
				reminder.getDescription(),
				reminder.getScheduledTime(),
				reminder.getStatus(),
				reminder.getCreatedAt());
	}

}
