package com.pingme.user.api;

import com.pingme.user.domain.User;
import java.time.Instant;

/**
 * Outbound contract for user resources.
 *
 * <p>Serialising a domain object directly would make every field a public API: adding an internal
 * field would silently change the JSON, and a JPA entity would additionally risk triggering lazy
 * loads during serialisation, outside the transaction. An explicit response record makes the
 * payload a deliberate choice.
 *
 * <p>{@link #from(User)} is the one-way projection domain → wire. It is a static factory on the
 * DTO rather than a method on {@code User}, because the domain must not know that HTTP exists.
 */
public record UserResponse(Long id, String name, String email, Instant createdAt) {

	public static UserResponse from(User user) {
		return new UserResponse(user.getId(), user.getName(), user.getEmail(), user.getCreatedAt());
	}

}
