/**
 * Audit module — an observer that records what happened.
 *
 * <h2>A module with only an infrastructure layer</h2>
 *
 * <pre>
 *   audit.infrastructure   ReminderAuditListener
 * </pre>
 *
 * <p>One class, one layer, and that is the honest shape of this module today. It has no rules
 * (nothing to decide), no use cases (nothing to orchestrate) and no domain (nothing to model). It
 * subscribes to events and writes a line. An event listener is an inbound adapter, so
 * {@code infrastructure} is where it goes.
 *
 * <p>Stage 9 is clear-eyed about this rather than embarrassed by it. Creating
 * {@code audit.domain}, {@code audit.application} and an {@code AuditService} that forwards one
 * call would add three files and zero information. Layers are there to separate concerns that
 * exist; inventing them to satisfy a diagram is cargo cult.
 *
 * <p>The module would grow layers the moment it grew responsibilities: an {@code audit_entries}
 * table, a retention rule ("keep 90 days, then archive"), a query API for support staff, a
 * tamper-evident hash chain. Then there is something to model and something to orchestrate, and
 * {@code domain} and {@code application} appear because they are needed — which is the only good
 * reason for a package to exist.
 *
 * <h2>Why audit is a module and not a utility</h2>
 *
 * <p>It could have been a method inside the reminder module. Keeping it separate buys the thing
 * events exist for: the reminder module has no idea it is being audited. Nothing in
 * {@code reminder} imports anything in {@code audit}, so this module can be added, changed or
 * deleted without touching the code that produces the facts it records. A compliance requirement
 * arriving next quarter is a new subscriber, not a change to the delivery path.
 */
package com.pingme.audit;
