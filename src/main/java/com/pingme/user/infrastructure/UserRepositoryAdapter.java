package com.pingme.user.infrastructure;

import com.pingme.user.domain.User;
import com.pingme.user.domain.UserRepository;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Repository;

/**
 * Stage 9 — The adapter that satisfies {@link UserRepository}.
 *
 * <p>Read the signature carefully, because it is the shape of every adapter in this codebase: a
 * class in the outer layer that <b>implements an interface declared in the inner layer</b>. The
 * arrow points inwards. {@code user.infrastructure} knows about {@code user.domain}; the domain has
 * never heard of this class.
 *
 * <p>Its job is translation, and nothing else:
 *
 * <pre>
 *   domain object  ──UserMapper──▶  JPA entity  ──Spring Data──▶  PostgreSQL
 *   domain object  ◀──UserMapper──  JPA entity  ◀──Spring Data──  PostgreSQL
 * </pre>
 *
 * <p>No business rules live here. If a rule ever feels like it belongs in an adapter, it is a sign
 * the rule is missing from the domain.
 *
 * <p>{@code @Repository} registers the bean and asks Spring to translate vendor-specific
 * persistence exceptions into its own {@code DataAccessException} hierarchy. That is another reason
 * this class exists: database exceptions stop at the boundary instead of travelling inwards.
 */
@Repository
public class UserRepositoryAdapter implements UserRepository {

	private final UserJpaRepository jpaRepository;

	UserRepositoryAdapter(UserJpaRepository jpaRepository) {
		this.jpaRepository = jpaRepository;
	}

	/**
	 * Inserts the user and maps the stored row back to a domain object.
	 *
	 * <p>Mapping back is not ceremony. {@code users.id} is a {@code BIGSERIAL}, so the id only
	 * exists after the INSERT. Returning the saved state is how the caller learns it.
	 */
	@Override
	public User save(User user) {
		UserEntity saved = jpaRepository.save(UserMapper.toNewEntity(user));
		return UserMapper.toDomain(saved);
	}

	@Override
	public Optional<User> findById(Long id) {
		return jpaRepository.findById(id).map(UserMapper::toDomain);
	}

	/**
	 * Normalises the address the same way {@link User} does before querying.
	 *
	 * <p>Without this, {@code findByEmail("Ada@Example.com")} would miss the row stored as
	 * {@code ada@example.com} and the duplicate-email check in {@code UserService} would let a
	 * second registration through. Normalisation is a domain rule, so the rule lives in
	 * {@code User}; this line exists because the query has to speak the stored form.
	 */
	@Override
	public Optional<User> findByEmail(String email) {
		if (email == null || email.isBlank()) {
			return Optional.empty();
		}
		return jpaRepository.findByEmail(email.trim().toLowerCase(Locale.ROOT)).map(UserMapper::toDomain);
	}

	@Override
	public void deleteAll() {
		jpaRepository.deleteAll();
	}

}
