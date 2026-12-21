package com.pingme.user.infrastructure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/**
 * Stage 9 — JPA mapping of one row in {@code users}.
 *
 * <p>This class has no behaviour and no rules. It exists so Hibernate has something to read and
 * write, and that is the entire point: all the {@code @Entity} / {@code @Column} machinery that
 * used to sit on the domain object now sits here, in the outermost layer, where a change to the
 * table is just a change to an adapter.
 *
 * <p>It is package-private except for what {@link UserMapper} and {@link UserJpaRepository} need.
 * Nothing outside {@code user.infrastructure} may reference it — the moment an entity escapes its
 * module's infrastructure, the table it maps becomes everyone's business.
 *
 * <h3>Why mutable fields and a no-args constructor</h3>
 *
 * <p>Hibernate instantiates entities reflectively and populates them field by field, so it needs a
 * no-args constructor and setters (or field access). Those are exactly the properties you do
 * <em>not</em> want on a domain object, where every change should go through a method that checks
 * an invariant. Keeping the two classes separate lets each be shaped by its own job: the entity
 * bends to the framework, the domain object stays strict.
 *
 * <p>{@code GenerationType.IDENTITY} delegates id generation to PostgreSQL's {@code BIGSERIAL}
 * (see {@code V1__create_users_table.sql}). The id is therefore unknown until the INSERT runs,
 * which is why {@link UserRepositoryAdapter#save} maps the saved entity back to a new domain
 * object instead of returning the one it was given.
 */
@Entity
@Table(name = "users")
public class UserEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, updatable = false)
	private String name;

	@Column(nullable = false, updatable = false, unique = true)
	private String email;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected UserEntity() {
		// Required by JPA.
	}

	UserEntity(Long id, String name, String email, Instant createdAt) {
		this.id = id;
		this.name = name;
		this.email = email;
		this.createdAt = createdAt;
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

}
