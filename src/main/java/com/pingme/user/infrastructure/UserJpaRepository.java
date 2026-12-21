package com.pingme.user.infrastructure;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Stage 9 — Spring Data repository for {@link UserEntity}. Infrastructure detail, not a port.
 *
 * <p>This is the interface that used to be the domain's {@code UserRepository}. It still exists,
 * because Spring Data generating queries from method names is genuinely useful — it just no longer
 * sits where the business rules can see it. Note the two differences from before:
 *
 * <ul>
 *   <li>Its type parameter is {@link UserEntity}, not the domain {@code User}.</li>
 *   <li>It is package-private, so only {@link UserRepositoryAdapter} can use it. Application code
 *       cannot reach a {@code JpaRepository}, by construction rather than by convention.</li>
 * </ul>
 *
 * <p>{@code findByEmail} is a <em>derived query</em>: Spring Data parses the method name and writes
 * {@code SELECT ... FROM users WHERE email = ?} at startup. Cheap for simple lookups, and the
 * reason the adapter below is almost entirely delegation.
 */
interface UserJpaRepository extends JpaRepository<UserEntity, Long> {

	Optional<UserEntity> findByEmail(String email);

}
