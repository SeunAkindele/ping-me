package com.pingme.user.infrastructure;

import com.pingme.user.domain.User;

/**
 * Stage 9 — Translates between {@link User} (domain) and {@link UserEntity} (table row).
 *
 * <p>A mapper is the visible cost of keeping the domain framework-free, so it is worth naming the
 * benefit it pays for: this class is the <b>only</b> place in the codebase that knows both shapes.
 * Change the table and you change the entity and this file. Change a business rule and you change
 * the domain. The two kinds of change stop colliding in the same class.
 *
 * <p>Written by hand on purpose. MapStruct or ModelMapper would remove a dozen lines and add a
 * build step, an annotation processor and a layer of generated code to debug. At this size,
 * explicit assignments that a reader can follow top to bottom are the better trade.
 *
 * <p>Note the asymmetry between the two directions: {@link #toDomain} runs the domain's validation
 * (via {@link User#restore}), so a row that violates an invariant fails loudly on the way out of
 * the database instead of quietly spreading through the application.
 */
final class UserMapper {

	private UserMapper() {
	}

	/** Row → domain. Validates as it rebuilds, so bad data cannot enter the application. */
	static User toDomain(UserEntity entity) {
		return User.restore(entity.getId(), entity.getName(), entity.getEmail(), entity.getCreatedAt());
	}

	/**
	 * Domain → a new row. Only called for inserts: {@code users} has no updatable column, so there
	 * is no "copy changes onto an existing entity" direction to write here.
	 */
	static UserEntity toNewEntity(User user) {
		return new UserEntity(null, user.getName(), user.getEmail(), user.getCreatedAt());
	}

}
