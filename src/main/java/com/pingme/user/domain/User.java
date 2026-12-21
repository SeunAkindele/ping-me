package com.pingme.user.domain;

import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Stage 2/9 — The user aggregate: plain Java, no framework.
 *
 * <p>Compare this with the Stage 2–8 version, which carried {@code @Entity}, {@code @Table},
 * {@code @Id}, {@code @GeneratedValue} and four {@code @Column}s. Nothing about the rules below
 * needed any of them. Those annotations described <em>a table</em>, and they have moved to where
 * that belongs: {@link com.pingme.user.infrastructure.UserEntity}.
 *
 * <p>What the separation actually buys:
 *
 * <ul>
 *   <li><b>Testability.</b> Email normalisation and validation can be tested with
 *       {@code User.create("Ada", " ADA@Example.com ")} — no Spring context, no PostgreSQL,
 *       no Testcontainers, milliseconds instead of seconds.</li>
 *   <li><b>No accidental coupling.</b> A JPA entity is tied to a Hibernate session: pass one
 *       across a thread or a transaction boundary and you get detached-entity surprises or a
 *       {@code LazyInitializationException}. This object is just data and behaviour; it is safe
 *       anywhere.</li>
 *   <li><b>Independent change.</b> Splitting {@code name} into first/last, or moving the table to
 *       a different schema, is an edit to the entity and the mapper. The rules do not move.</li>
 * </ul>
 *
 * <h3>Why validation lives here and not in the controller</h3>
 *
 * <p>{@code @Email} on the request DTO rejects obvious nonsense early, which is a good HTTP
 * courtesy. But it only protects the one road that passes through that DTO. A data import, an
 * admin tool, a test fixture or a future gRPC adapter all bypass it. The invariant "a user always
 * has a non-blank name and a normalised, well-formed email" is enforced in the constructor, so a
 * {@code User} that violates it cannot be constructed at all, by anyone.
 *
 * <h3>Two factory methods, two different situations</h3>
 *
 * <ul>
 *   <li>{@link #create(String, String)} — a brand-new user. No id yet (the database assigns it);
 *       {@code createdAt} is stamped now.</li>
 *   <li>{@link #restore(Long, String, String, Instant)} — rehydrating a row that already exists.
 *       An id is mandatory, and {@code createdAt} comes from storage rather than the clock. This
 *       is what {@link com.pingme.user.infrastructure.UserMapper} calls.</li>
 * </ul>
 *
 * <p>Both run the same validation, so a corrupt row is caught on the way out of the database
 * rather than silently flowing through the application.
 */
public final class User {

	private static final Pattern EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

	private final Long id;
	private final String name;
	private final String email;
	private final Instant createdAt;

	private User(Long id, String name, String email, Instant createdAt) {
		this.id = id;
		this.name = requireName(name);
		this.email = requireEmail(email);
		this.createdAt = Objects.requireNonNull(createdAt, "createdAt is required");
	}

	/** A new user that has never been stored; {@link #getId()} is {@code null} until it is saved. */
	public static User create(String name, String email) {
		return new User(null, name, email, Instant.now());
	}

	/** Rebuilds a user from stored state. Used by the persistence adapter, not by use cases. */
	public static User restore(Long id, String name, String email, Instant createdAt) {
		Objects.requireNonNull(id, "id is required");
		return new User(id, name, email, createdAt);
	}

	public Long getId() {
		return id;
	}

	public String getName() {
		return name;
	}

	public String getEmail() {
		return email;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	private static String requireName(String name) {
		if (name == null || name.isBlank()) {
			throw new IllegalArgumentException("name is required");
		}
		return name.trim();
	}

	/**
	 * Normalises before validating, and stores the normalised form. Email is case-insensitive in
	 * practice, so storing {@code Ada@Example.com} and {@code ada@example.com} as two different
	 * users would be a bug — and the unique index on {@code users.email} is case-sensitive, so it
	 * would not catch it. Normalising in the domain means every path into storage is consistent.
	 *
	 * <p>{@code Locale.ROOT} matters: {@code toLowerCase()} with a Turkish locale maps
	 * {@code "I"} to a dotless {@code "ı"}, so the same address would normalise differently
	 * depending on the server's locale.
	 */
	private static String requireEmail(String email) {
		if (email == null || email.isBlank()) {
			throw new IllegalArgumentException("email is required");
		}
		String normalized = email.trim().toLowerCase(Locale.ROOT);
		if (!EMAIL.matcher(normalized).matches()) {
			throw new IllegalArgumentException("email is invalid");
		}
		return normalized;
	}

	/**
	 * Identity is the database id: two objects describe the same user when they describe the same
	 * row. An unsaved user ({@code id == null}) is equal only to itself, because there is nothing
	 * yet to compare.
	 */
	@Override
	public boolean equals(Object other) {
		if (this == other) {
			return true;
		}
		if (!(other instanceof User user)) {
			return false;
		}
		return id != null && id.equals(user.id);
	}

	/**
	 * Constant on purpose. The id is assigned by the database, so hashing it would change an
	 * object's hash code after it is saved and lose it inside any {@code HashSet} or
	 * {@code HashMap} it had been put in. A constant is correct, if unselective.
	 */
	@Override
	public int hashCode() {
		return getClass().hashCode();
	}

	@Override
	public String toString() {
		return "User{id=%s, email=%s}".formatted(id, email);
	}

}
