package com.pingme.reminder.application;

import java.time.Instant;

/**
 * Stage 9 — The input contract of the "create a reminder" use case, owned by the application layer.
 *
 * <p>Why this exists, when {@code CreateReminderRequest} in {@code reminder.api} already carries
 * the same four values: because they are different contracts that change for different reasons, and
 * the dependency rule runs {@code api → application}, never back.
 *
 * <ul>
 *   <li>{@code CreateReminderRequest} is an <b>HTTP contract</b>. It has Bean Validation
 *       annotations, it is bound from JSON, and its field names are a published API that clients
 *       depend on.</li>
 *   <li>{@code CreateReminderCommand} is a <b>use-case contract</b>. It has no annotations and no
 *       serialisation concerns, and it is equally callable from a test, a scheduler, a CLI or a
 *       future message consumer.</li>
 * </ul>
 *
 * <p>If {@link ReminderService} accepted the request DTO instead, the use case would only be
 * reachable over HTTP, and renaming a JSON field would be a change to the application layer. The
 * controller translating between the two is the adapter doing its job.
 *
 * <p>Why a record rather than four parameters: {@link com.pingme.user.application.UserService}
 * takes {@code (String name, String email)} directly, because two parameters are hard to confuse.
 * This use case takes four, two of them adjacent strings — {@code title} and {@code description} —
 * which is exactly the shape that lets a caller swap them and get no compiler error. Naming them is
 * cheap insurance. The rule is judgement, not ceremony: wrap when the signature stops documenting
 * itself.
 */
public record CreateReminderCommand(Long userId, String title, String description, Instant scheduledTime) {
}
