/**
 * Reminder module — the core of the product: create a reminder, notice when it is due, queue it,
 * deliver it, and retry when delivery fails.
 *
 * <h2>Layers</h2>
 *
 * <pre>
 *   reminder.api             ReminderController + its request/response DTOs
 *   reminder.application     ReminderService (CRUD use cases)
 *                            ReminderClaimService (producer: claim due reminders, enqueue jobs)
 *                            ReminderJobService (consumer: send, record, retry, dead-letter)
 *   reminder.domain          Reminder, ReminderJob, their status enums, RetryPolicy,
 *                            the two repository PORTS, and domain.event
 *   reminder.infrastructure  JPA entities, mappers, Spring Data repositories, port adapters,
 *                            the scheduler and worker loops, configuration binding
 * </pre>
 *
 * <h2>Stage 9 — what changed</h2>
 *
 * <p>Nothing about the behaviour. Every Stage 5–8 guarantee still holds: one claim loop for the
 * whole process, {@code FOR UPDATE SKIP LOCKED} against duplicate processing, exponential backoff,
 * a dead letter queue, stuck-job recovery, {@code AFTER_COMMIT} events. What changed is where each
 * of those lives, and three moves are worth singling out.
 *
 * <h3>1. The domain lost its annotations</h3>
 *
 * <p>{@code Reminder} and {@code ReminderJob} were JPA entities carrying the state machine. They
 * are now plain Java, paired with {@code ReminderEntity} / {@code ReminderJobEntity} in
 * infrastructure. The state machines — which transition is legal, when an attempt is spent, how a
 * retry is recorded — are the most valuable code in the project, and they are now testable with
 * {@code new} and an {@code Instant}.
 *
 * <h3>2. The association became a reference</h3>
 *
 * <p>{@code Reminder} held a {@code @ManyToOne User}. It now holds a {@code Long userId}, and
 * {@code ReminderJob} holds a {@code Long reminderId} instead of a {@code @ManyToOne Reminder}.
 * Aggregates reference each other by identity; only the <em>inside</em> of an aggregate is loaded
 * as an object graph. The consequences are all improvements:
 *
 * <ul>
 *   <li>No lazy loading, so no {@code LazyInitializationException}, and no accidental N+1 query
 *       when the worker walks a batch of jobs.</li>
 *   <li>The reminder module can no longer read or write another module's table through an ORM
 *       association. It asks {@link com.pingme.user.application.UserDirectory} instead.</li>
 *   <li>The code already looks the way it would if the user module moved to its own service: an
 *       id you hold, and a call you make.</li>
 * </ul>
 *
 * <p>The database is unchanged — {@code reminders.user_id} is still a foreign key with the same
 * index. We stopped modelling the association in Java, not in PostgreSQL.
 *
 * <h3>3. Persistence became explicit</h3>
 *
 * <p>This is the one genuine cost, and it should not be glossed over. With JPA entities, mutating
 * a loaded object was enough: Hibernate's dirty checking wrote the change at flush time.
 * Framework-free domain objects are not managed by anything, so an application service that calls
 * {@code job.markCompleted(now)} must also call {@code reminderJobRepository.save(job)}.
 *
 * <p>More typing, and a new way to introduce a bug — forget the {@code save} and the change
 * evaporates. What it buys is that the write is <em>visible</em>. Stage 5–8 code changed the
 * database as a side effect of a method call and a commit boundary; that is convenient until the
 * day you have to reason about exactly what a transaction wrote.
 *
 * <h2>Flow, end to end</h2>
 *
 * <pre>
 *   POST /reminders
 *     ReminderController → ReminderService → UserDirectory (recipient exists?)
 *                                         → ReminderRepository.save(PENDING)
 *                                         → publish ReminderCreatedEvent
 *
 *   every 30s  ReminderScheduler → ReminderClaimService.claimDueReminders
 *                                    lock due PENDING rows (SKIP LOCKED)
 *                                    reminder → PROCESSING, insert QUEUED job
 *
 *   every 10s  ReminderJobWorker → ReminderJobService.recoverStuckJobs   (crashed workers)
 *                                → ReminderJobService.claimQueuedJobs    (one transaction)
 *                                → ReminderJobService.processJob         (one per job)
 *                                     NotificationSender.send
 *                                     success → COMPLETED / SENT + publish ReminderSentEvent
 *                                     transient → QUEUED + backoff
 *                                     permanent or exhausted → FAILED (dead letter)
 * </pre>
 */
package com.pingme.reminder;
