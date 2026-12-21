package com.pingme.shared.api;

/**
 * Stage 1 — Response body for {@code GET /health}.
 */
public record HealthResponse(String status) {
}
