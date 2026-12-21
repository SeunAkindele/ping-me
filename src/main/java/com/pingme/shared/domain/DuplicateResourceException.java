package com.pingme.shared.domain;

/**
 * Signals a uniqueness violation, such as registering an email that already exists.
 *
 * <p>Stage 9 — Framework-free for the same reason as {@link ResourceNotFoundException}: the domain
 * names the failure, and {@link com.pingme.shared.api.GlobalExceptionHandler} decides it is
 * {@code 409 Conflict} over HTTP.
 */
public final class DuplicateResourceException extends RuntimeException {

	public DuplicateResourceException(String message) {
		super(message);
	}

}
