package com.pingme.shared.api;

/**
 * Stage 1 — Response body for {@code GET /hello}. A {@code record} is immutable, which is what
 * you want for something that only travels outwards onto the wire.
 */
public record HelloResponse(String message) {
}
