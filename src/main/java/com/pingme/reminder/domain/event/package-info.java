/**
 * Domain events published by the reminder module.
 *
 * <p>Stage 9 — These records moved from {@code com.pingme.reminder.event} to
 * {@code com.pingme.reminder.domain.event}, and the nesting is the statement: an event is domain
 * vocabulary. It describes something that became true inside this module's rules, in the module's
 * own language, and it is plain Java with no framework on it.
 *
 * <p>They are also this module's <b>published contract</b>, alongside nothing else. Other modules
 * are allowed to depend on these types — {@code notification} and {@code audit} both do — because
 * an immutable record of three to seven fields is a safe thing to couple to. They are not allowed
 * to depend on {@code Reminder}, {@code ReminderJob}, the ports, or anything in
 * {@code reminder.infrastructure}.
 *
 * <p>Dependency direction: subscribers depend on the publisher's events, never the reverse.
 * {@code ReminderService} does not import a single listener, and deleting every listener in the
 * application would leave reminders working exactly as before. That is what "loosely coupled"
 * means in practice, and it is testable: try deleting one.
 */
package com.pingme.reminder.domain.event;
