/**
 * Notification module — how a message reaches a person.
 *
 * <h2>Layers</h2>
 *
 * <pre>
 *   notification.application     NotificationSender (the PORT), ReminderNotification (payload),
 *                                and the three-way exception hierarchy that classifies failures
 *   notification.infrastructure  ConsoleNotificationSender (outbound adapter),
 *                                ReminderEventNotificationListener (inbound adapter)
 * </pre>
 *
 * <h2>Why there is no domain layer</h2>
 *
 * <p>Stage 9 gives each module the layers it needs and no more. This module has no business rules
 * of its own: it does not decide who gets reminded or when, it only carries a message out of the
 * system. What it owns is a <b>contract</b> ({@code NotificationSender}) and the adapters that
 * fulfil or trigger it.
 *
 * <p>Inventing an empty {@code notification.domain} for symmetry would make the structure less
 * informative, not more. The shape of a module is evidence about what it does, so a reader should
 * be able to tell at a glance that {@code reminder} is where the thinking happens and
 * {@code notification} is a boundary. Symmetry imposed for its own sake destroys that signal.
 *
 * <h2>Both kinds of adapter, in one small module</h2>
 *
 * <p>This module is a compact illustration of the two directions an adapter can face:
 *
 * <ul>
 *   <li><b>Outbound (driven).</b> {@code ConsoleNotificationSender} implements a port the
 *       application declares. The application calls it. Replacing it with SMTP or Twilio is a new
 *       class and a configuration change.</li>
 *   <li><b>Inbound (driving).</b> {@code ReminderEventNotificationListener} is called <em>by</em>
 *       the framework when an event fires, and turns that trigger into work. Controllers,
 *       schedulers and message consumers are all the same species.</li>
 * </ul>
 *
 * <h2>Dependencies</h2>
 *
 * <p>This module depends on {@code reminder.domain.event} — the reminder module's published events
 * — and on nothing else outside itself. Crucially, the reminder module does not depend on this one:
 * {@code ReminderJobService} calls the {@code NotificationSender} port, and Spring injects whichever
 * adapter is registered. Delete every class in {@code notification.infrastructure} and the reminder
 * module still compiles.
 */
package com.pingme.notification;
