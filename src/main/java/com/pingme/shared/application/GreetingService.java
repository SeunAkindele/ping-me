package com.pingme.shared.application;

/**
 * Stage 1 — Port for the greeting used by {@code GET /hello}.
 *
 * <p>Stage 9 — The interface sits in {@code application} and its implementation in
 * {@code infrastructure}. That split is the smallest possible example of the rule the whole
 * codebase follows: the layer that <em>needs</em> a capability declares the interface, and the
 * outer layer supplies it. {@link com.pingme.shared.api.HelloController} depends on this type and
 * has no idea a {@code DefaultGreetingService} exists.
 */
public interface GreetingService {

	String greet();

}
