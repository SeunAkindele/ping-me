package com.pingme.user.api;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Inbound contract for {@code POST /users}.
 *
 * <p>Stage 9 — This moved from {@code user.dto} to {@code user.api}: a request DTO is part of the
 * HTTP adapter, not a layer of its own. Keeping it next to the controller makes the pairing
 * obvious and means the whole HTTP surface of the module is one small package.
 *
 * <p>Why a separate type instead of accepting {@link com.pingme.user.domain.User}:
 *
 * <ul>
 *   <li>The wire shape and the business shape change for different reasons. Adding an optional
 *       {@code timezone} to the API should not alter a domain invariant, and vice versa.</li>
 *   <li>Binding JSON straight onto a domain object means the caller chooses which fields to set —
 *       including {@code id} or {@code createdAt}. That is the classic mass-assignment hole.</li>
 *   <li>Validation annotations are HTTP-edge concerns. They give a clean 400 before the request
 *       reaches any logic, and they stay out of the domain.</li>
 * </ul>
 *
 * <p>{@code @Email} here and {@code requireEmail} in {@link com.pingme.user.domain.User} are not
 * duplication: this one is a fast courtesy for one road in, the other is the invariant that holds
 * for every road in.
 */
public record CreateUserRequest(
		@NotBlank @Size(max = 255) String name,
		@NotBlank @Email @Size(max = 255) String email) {
}
