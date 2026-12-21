package com.pingme.user.api;

import com.pingme.user.application.UserService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Stage 4/9 — HTTP adapter for the user module.
 *
 * <p>Request flow: HTTP → this controller → {@link UserService} → {@code UserRepository} port →
 * {@code UserRepositoryAdapter} → PostgreSQL.
 *
 * <p>The controller does five things and nothing else: map a URL, validate the body, unpack the
 * request into use-case arguments, delegate, and project the result onto a response DTO. No
 * database access, no business rules, no {@code try/catch} — failures travel to
 * {@code GlobalExceptionHandler}.
 *
 * <p>That unpacking and projecting is the adapter's real work. It is what lets {@link UserService}
 * stay ignorant of HTTP: the JSON shape can change here without the use case noticing, and the use
 * case can be called from a test or a future CLI without constructing a request object.
 *
 * <p>Stage 9 makes "controllers must not know database details" structural rather than advisory.
 * {@code user.api} can see {@code user.application} and {@code user.domain}; it cannot see
 * {@code user.infrastructure}, and the Spring Data repository in there is package-private anyway.
 * The shortcut is unavailable, so it cannot be taken under deadline pressure.
 */
@RestController
@RequestMapping("/users")
public class UserController {

	private final UserService userService;

	public UserController(UserService userService) {
		this.userService = userService;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public UserResponse createUser(@Valid @RequestBody CreateUserRequest request) {
		return UserResponse.from(userService.register(request.name(), request.email()));
	}

}
