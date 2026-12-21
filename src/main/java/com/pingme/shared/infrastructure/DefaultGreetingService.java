package com.pingme.shared.infrastructure;

import com.pingme.shared.application.GreetingService;
import org.springframework.stereotype.Service;

/**
 * Stage 1/9 — The adapter behind {@link GreetingService}.
 *
 * <p>{@code @Service} registers it in the Spring context, which is why the annotation belongs
 * here and not on the interface: being a Spring bean is an infrastructure fact, not part of the
 * contract. A test can implement {@link GreetingService} with a lambda and never load Spring.
 */
@Service
public class DefaultGreetingService implements GreetingService {

	@Override
	public String greet() {
		return "Hello from PingMe";
	}

}
