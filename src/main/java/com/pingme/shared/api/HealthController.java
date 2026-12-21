package com.pingme.shared.api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Stage 1 — Liveness probe: "is this process running?"
 *
 * <p>Deliberately touches nothing. It checks no database and calls no service, because a liveness
 * probe that depends on PostgreSQL will report the application as dead during a database blip and
 * invite an orchestrator to restart a perfectly healthy container. Checking whether dependencies
 * are usable is a <em>readiness</em> probe, which is a different endpoint with different
 * consequences.
 */
@RestController
public class HealthController {

	@GetMapping("/health")
	public HealthResponse health() {
		return new HealthResponse("UP");
	}

}
