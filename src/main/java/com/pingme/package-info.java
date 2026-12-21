/**
 * PingMe — a modular monolith for scheduling and delivering personal reminders.
 *
 * <h2>Stage 9 — Clean / modular architecture</h2>
 *
 * <p>Stages 0–8 grew the system feature by feature, and the packages grew with it: by Stage 8
 * {@code com.pingme.reminder} held an entity, a controller, three services, four repositories, a
 * scheduler, a worker and two configuration records side by side. Everything worked, but nothing
 * said which of those classes a newcomer may safely change, and nothing stopped a controller from
 * injecting a repository "just this once". Stage 9 does not add a feature. It makes the structure
 * state the rules that were previously only in our heads.
 *
 * <h3>Modules (vertical slices)</h3>
 *
 * <p>The top-level packages are <b>business capabilities</b>, not technical layers. This is the
 * seam along which a modular monolith is later split into services, so it has to follow the
 * business, not the framework.
 *
 * <ul>
 *   <li>{@link com.pingme.user} — who owns reminders.</li>
 *   <li>{@link com.pingme.reminder} — the reminder lifecycle: create, claim when due, queue and
 *       deliver with retries. The core of the product.</li>
 *   <li>{@link com.pingme.notification} — how a message reaches a person.</li>
 *   <li>{@link com.pingme.audit} — an observer that records what happened.</li>
 *   <li>{@link com.pingme.shared} — the few genuinely cross-cutting pieces. Deliberately small:
 *       a fat "shared" package is how a modular monolith quietly turns back into a ball of mud.</li>
 * </ul>
 *
 * <h3>Layers (inside each module)</h3>
 *
 * <pre>
 *   api             inbound HTTP adapters: controllers and their request/response DTOs
 *   application     use cases: orchestration, transaction boundaries, event publishing
 *   domain          entities, value objects, business rules, and the repository PORTS
 *   infrastructure  adapters: JPA entities, mappers, Spring Data repositories, schedulers,
 *                   workers, external clients, configuration binding
 * </pre>
 *
 * <p>A module only has the layers it needs. {@link com.pingme.notification} has no domain of its
 * own — it owns a port and its adapters. {@link com.pingme.audit} is nothing but an adapter today.
 * Inventing empty layers for symmetry is noise, not architecture.
 *
 * <h3>The dependency rule</h3>
 *
 * <pre>
 *   api ──────────▶ application ──────────▶ domain
 *                        ▲                    ▲
 *                        └── infrastructure ──┘
 * </pre>
 *
 * <p>Dependencies point <b>inwards</b>, towards the domain. The domain points at nothing. That one
 * arrow direction is the whole of clean architecture; everything else is a consequence of it:
 *
 * <ul>
 *   <li><b>A controller cannot reach the database.</b> {@code api} depends on {@code application}
 *       only, so the shortcut "inject the repository into the controller" is not available. HTTP
 *       concerns (status codes, JSON shapes, validation annotations) stay at the edge.</li>
 *   <li><b>The domain does not depend on a framework.</b> No class in any {@code domain} package
 *       imports Spring, Jakarta Persistence or Jackson. The business rules are plain Java, so they
 *       are unit-testable in milliseconds with no container and no database — see
 *       {@code RetryPolicyTest}. They also survive a framework migration: Hibernate to jOOQ, or
 *       Spring MVC to something else, changes adapters, not rules.</li>
 *   <li><b>Infrastructure implements interfaces the domain declares.</b> The domain says "I need to
 *       be able to store a reminder" ({@code ReminderRepository}); infrastructure answers with a
 *       JPA adapter. The abstraction is owned by the layer that <em>uses</em> it, not by the one
 *       that implements it. That inverted ownership is what makes the arrow point inwards at all,
 *       and it is the Dependency Inversion Principle in one sentence.</li>
 * </ul>
 *
 * <h3>Cross-module rules</h3>
 *
 * <p>A module may depend on another module's {@code application} contract (a published interface
 * such as {@link com.pingme.user.application.UserDirectory}, or a domain event). It must never
 * reach into another module's {@code infrastructure}, and never into another module's entities or
 * tables. The reminder module stores a {@code userId}; it has never seen a {@code User} object and
 * cannot write to the {@code users} table.
 *
 * <h3>What this costs</h3>
 *
 * <p>Honesty matters more than purity. Keeping the domain free of JPA means hand-written mappers
 * and losing Hibernate's automatic dirty checking, so application services now call
 * {@code save(...)} explicitly. That is more code than annotating the domain object directly. The
 * trade is deliberate: explicit persistence at the boundary, in exchange for a domain that no
 * framework can reach into. On a small project either choice is defensible — what matters is
 * choosing on purpose and being able to say why.
 */
package com.pingme;
