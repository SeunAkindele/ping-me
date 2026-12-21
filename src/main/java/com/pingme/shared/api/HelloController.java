package com.pingme.shared.api;

import com.pingme.shared.application.GreetingService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Stage 1 — Minimal endpoint demonstrating constructor dependency injection.
 *
 * <p>Stage 9 — Note what this class can and cannot see. It imports a port from
 * {@code shared.application}; it has no access to {@code shared.infrastructure}. Even in a class
 * this trivial, the layering means the HTTP edge cannot grow a dependency on a concrete
 * implementation by accident.
 */
@RestController
public class HelloController {

	private final GreetingService greetingService;

	public HelloController(GreetingService greetingService) {
		this.greetingService = greetingService;
	}

	@GetMapping("/hello")
	public HelloResponse hello() {
		return new HelloResponse(greetingService.greet());
	}

}
