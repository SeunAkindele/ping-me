package com.pingme.shared.domain;

/**
 * Signals that a caller referenced an entity that does not exist.
 *
 * <p>Stage 9 — This lives in a {@code domain} package, so it is plain Java: no
 * {@code @ResponseStatus}, no Spring, no HTTP. The domain states <em>what went wrong</em>; the
 * edge decides how that looks to a client. {@link com.pingme.shared.api.GlobalExceptionHandler}
 * turns it into {@code 404 Not Found} for REST, and a future gRPC or CLI adapter could map the
 * same exception to its own vocabulary without the domain changing.
 *
 * <p>Annotating this class with {@code @ResponseStatus(NOT_FOUND)} would be shorter by one file —
 * and would make the rule "the domain does not depend on a framework" a lie, in the one place a
 * reader is most likely to copy from.
 */
public final class ResourceNotFoundException extends RuntimeException {

	public ResourceNotFoundException(String message) {
		super(message);
	}

}
