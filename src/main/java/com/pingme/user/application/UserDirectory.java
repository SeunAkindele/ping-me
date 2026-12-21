package com.pingme.user.application;

import com.pingme.shared.domain.ResourceNotFoundException;

/**
 * Stage 9 — The user module's published API for other modules.
 *
 * <p>This interface is the <b>only</b> legal way into the user module from outside. Everything
 * else — {@code User}, {@code UserRepository}, {@code UserEntity}, the {@code users} table — is
 * internal.
 *
 * <h3>What this replaced</h3>
 *
 * <p>Before Stage 9, {@code ReminderService} injected {@code UserService} and called
 * {@code requireUser(id)}, which returned a JPA-mapped {@code User}. Two problems followed from
 * that one line:
 *
 * <ul>
 *   <li>The reminder module held a persistent entity belonging to another module. It could read
 *       anything on it, and Hibernate would happily let it be modified and flushed — a write to
 *       another module's table from outside that module.</li>
 *   <li>{@code Reminder} stored that object as a {@code @ManyToOne} association, which made the
 *       two tables, and the two modules, one unit at the ORM level.</li>
 * </ul>
 *
 * <p>Now the reminder module asks for a {@link UserAccount}: three read-only fields it can use and
 * cannot write back. It stores a {@code userId}, exactly as it would across a network boundary.
 *
 * <h3>Why an interface rather than just a class</h3>
 *
 * <p>Consumers depend on this type, and {@link UserService} implements it. So the dependency is on
 * a contract that names only what neighbours are allowed to do, while the implementing class is
 * free to also hold the module's own internal use cases ({@code createUser}) without exposing them.
 * It is also the natural place for a remote adapter later: an {@code HttpUserDirectory} would
 * implement this and nothing else in the application would change.
 */
public interface UserDirectory {

	/**
	 * Returns the account for {@code userId}.
	 *
	 * <p>"Require" rather than "find": the caller is asserting the user must exist, so a missing
	 * one is an error, not an empty {@code Optional} to be handled. That keeps the common path in
	 * callers free of null checks, and {@code GlobalExceptionHandler} turns the failure into a 404.
	 *
	 * @throws ResourceNotFoundException if no user has that id
	 */
	UserAccount requireAccount(Long userId);

}
