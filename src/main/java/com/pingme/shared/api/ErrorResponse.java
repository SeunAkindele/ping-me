package com.pingme.shared.api;

import java.time.Instant;

/**
 * Stable JSON shape for every API error, produced by {@link GlobalExceptionHandler}.
 *
 * <p>One error shape across all endpoints is part of the API contract: clients can parse failures
 * generically instead of special-casing each route. Note what it does not contain — no stack
 * trace, no SQL, no exception class name. Those leak implementation details to callers and, in a
 * public API, to attackers.
 */
public record ErrorResponse(Instant timestamp, int status, String error, String message) {
}
