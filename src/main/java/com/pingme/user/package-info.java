/**
 * User module — who owns reminders.
 *
 * <h2>Layers</h2>
 *
 * <pre>
 *   user.api             UserController, CreateUserRequest, UserResponse
 *   user.application     UserService, and the published contract UserDirectory / UserAccount
 *   user.domain          User (plain Java), UserRepository (port)
 *   user.infrastructure  UserEntity (JPA), UserJpaRepository, UserMapper, UserRepositoryAdapter
 * </pre>
 *
 * <h2>Stage 9 — what changed and why</h2>
 *
 * <p>Before Stage 9, {@code User} was a single class that was simultaneously the business entity,
 * the JPA mapping and the thing other modules passed around. It carried {@code @Entity},
 * {@code @Table} and {@code @Column}, which means the business rules in it could not be exercised
 * without Hibernate on the classpath, and any change to the table shape was a change to the domain.
 *
 * <p>Stage 9 splits that one class in two:
 *
 * <ul>
 *   <li>{@link com.pingme.user.domain.User} — plain Java. It validates the name, normalises and
 *       validates the email, and knows nothing about tables or frameworks.</li>
 *   <li>{@link com.pingme.user.infrastructure.UserEntity} — a JPA mapping of a row in
 *       {@code users}. It has no rules; it is a typed view of the table.</li>
 * </ul>
 *
 * <p>{@link com.pingme.user.infrastructure.UserMapper} translates between them. That mapper is the
 * price of the separation, and it buys two things: the domain can be tested without a database,
 * and the table can be reshaped (a column split, a rename, a different store entirely) by editing
 * the entity and the mapper while the rules stay untouched.
 *
 * <h2>The published contract</h2>
 *
 * <p>The reminder module needs a recipient's name and email. It does <em>not</em> get
 * {@link com.pingme.user.domain.User}, and it certainly does not get
 * {@code UserJpaRepository} or the {@code users} table. Instead this module publishes a narrow
 * interface, {@link com.pingme.user.application.UserDirectory}, returning a flat
 * {@link com.pingme.user.application.UserAccount} record.
 *
 * <p>That is deliberate, and it is the rule that keeps a modular monolith splittable:
 *
 * <ul>
 *   <li>The neighbour depends on a contract of three fields, not on an aggregate with rules and a
 *       lifecycle it has no business touching.</li>
 *   <li>The contract is the only thing that has to stay stable. Everything behind it — rules,
 *       entity, table — is free to change.</li>
 *   <li>If the user module ever becomes its own service, {@code UserDirectory} is already the
 *       service boundary: a new adapter makes an HTTP call, and the reminder module does not
 *       notice.</li>
 * </ul>
 */
package com.pingme.user;
