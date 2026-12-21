package com.pingme.reminder.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

/**
 * Inbound contract for {@code POST /reminders}.
 *
 * <p>Stage 9 — Moved from {@code reminder.dto} to {@code reminder.api}: a request DTO is part of
 * the HTTP adapter, not a layer of its own. {@code dto} described the <em>kind</em> of object;
 * {@code api} describes what it is <em>for</em>, which is the more useful thing for a package name
 * to say.
 *
 * <p>The validation annotations stop malformed input at the edge, before it reaches any logic:
 * {@code @Size(max = 255)} matches the {@code VARCHAR(255)} in {@code V2__create_reminders_table.sql},
 * so an over-long title becomes a 400 rather than a database error surfacing as a 500.
 *
 * <p>{@code scheduledTime} is an {@link Instant}, so the wire format is ISO-8601 UTC
 * ({@code 2026-11-27T10:00:00Z}). Time zones are a presentation concern: store and transport an
 * absolute instant, and convert for display. A reminder "tomorrow at 10am" is resolved against the
 * user's zone by the client, before it ever gets here — which keeps the server from having to guess
 * what "10am" meant for someone travelling.
 */
public record CreateReminderRequest(
		@NotNull Long userId,
		@NotBlank @Size(max = 255) String title,
		@Size(max = 4000) String description,
		@NotNull Instant scheduledTime) {
}
