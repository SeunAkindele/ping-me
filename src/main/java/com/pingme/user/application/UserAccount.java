package com.pingme.user.application;

import com.pingme.user.domain.User;

/**
 * Stage 9 — The user module's published view of a user, for other modules to consume.
 *
 * <p>Three fields, immutable, no behaviour. That is the point. When the reminder module needs to
 * know where to send a notification, it gets this record — not {@link User}.
 *
 * <h3>Why not just hand over the domain object?</h3>
 *
 * <ul>
 *   <li><b>An aggregate is not a contract.</b> {@code User} exists to protect its own invariants.
 *       Sharing it invites neighbours to depend on its methods, and then every rule change in the
 *       user module becomes a compile error somewhere else. A record is a frozen, minimal
 *       statement of fact.</li>
 *   <li><b>It keeps the seam visible.</b> This record is the complete list of what the rest of the
 *       application knows about a user. Anyone can read it in five seconds and see the blast
 *       radius of a change.</li>
 *   <li><b>It is already a service boundary.</b> If the user module is ever extracted, this record
 *       is the JSON payload. Nothing on the consuming side has to change.</li>
 * </ul>
 *
 * <p>It lives in {@code application} rather than {@code domain} because it is not a business
 * concept — it is an integration contract, deliberately shaped by what the consumer needs.
 *
 * @param id    identifier other modules store as a reference (reminders keep a {@code userId})
 * @param name  display name used when addressing the person
 * @param email where notifications go
 */
public record UserAccount(Long id, String name, String email) {

	/** Narrows a domain user to the published contract. Called only inside the user module. */
	static UserAccount from(User user) {
		return new UserAccount(user.getId(), user.getName(), user.getEmail());
	}

}
