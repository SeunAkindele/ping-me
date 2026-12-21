package com.pingme.user.domain;

import java.util.Optional;

/**
 * Stage 9 — The persistence <b>port</b> for {@link User}, owned by the domain.
 *
 * <p>This is the hinge of the whole architecture, so it is worth being precise about what changed.
 *
 * <p>Before Stage 9 this interface read {@code extends JpaRepository<User, Long>}. That one phrase
 * made the domain depend on Spring Data, which depends on JPA, which depends on Hibernate. It also
 * handed every caller around sixty inherited methods — {@code flush()}, {@code getReferenceById()},
 * {@code findAll(Pageable)} — none of which this application needs, and some of which leak
 * persistence semantics straight into use cases.
 *
 * <p>Now the interface is plain Java and lists only the four operations the user module actually
 * performs. The implementation,
 * {@link com.pingme.user.infrastructure.UserRepositoryAdapter}, lives in infrastructure.
 *
 * <h3>Why the domain owns the interface</h3>
 *
 * <p>Ownership decides which way the dependency arrow points.
 *
 * <pre>
 *   Without inversion:  application ──▶ Spring Data JPA ──▶ Hibernate ──▶ PostgreSQL
 *   With inversion:     application ──▶ UserRepository (domain)
 *                                              ▲
 *                       infrastructure ────────┘  implements
 * </pre>
 *
 * <p>Same call at runtime, opposite compile-time direction. The consequences:
 *
 * <ul>
 *   <li>The domain and the use cases compile with no persistence library present at all.</li>
 *   <li>The interface is shaped by the business ("find the user with this email"), not by what a
 *       framework happens to generate.</li>
 *   <li>Swapping Hibernate for jOOQ, MongoDB or an in-memory map is a new class in
 *       infrastructure. Nothing inside changes.</li>
 *   <li>A unit test substitutes a {@code HashMap}-backed implementation in three lines, with no
 *       mocking library and no database.</li>
 * </ul>
 *
 * <p>Note the vocabulary: this port speaks of {@link User}, never of {@code UserEntity}. The
 * domain does not know a JPA entity exists; translation is the adapter's job.
 */
public interface UserRepository {

	/**
	 * Stores a new user and returns the stored state.
	 *
	 * <p>The return value matters: a new {@link User} has no id until the database assigns one, so
	 * the caller must use the returned instance rather than the one it passed in.
	 */
	User save(User user);

	Optional<User> findById(Long id);

	/**
	 * Looks a user up by email. The caller passes a raw address; the adapter normalises it the same
	 * way {@link User} does, so lookup and storage can never disagree about case.
	 */
	Optional<User> findByEmail(String email);

	/**
	 * Removes every user. Housekeeping for tests and administrative tooling — it is on the port
	 * because the port is the only way in, not because the business has a "delete all users" use
	 * case.
	 */
	void deleteAll();

}
