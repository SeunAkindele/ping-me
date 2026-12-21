package com.pingme.reminder.infrastructure;

import com.pingme.reminder.domain.RetryPolicy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Stage 9 — Wires the reminder module's framework-free domain objects into the Spring context.
 *
 * <p>Most beans in this application need no configuration class: a {@code @Service} or
 * {@code @Repository} annotation is enough, because those classes are allowed to know about Spring.
 * {@link RetryPolicy} is not — it is domain code, and the whole point of Stage 9 is that it carries
 * no annotations at all.
 *
 * <p>So somebody has to construct it, and that somebody belongs in infrastructure. This is the
 * general pattern for getting a clean object into a container:
 *
 * <pre>
 *   domain          a plain object with rules and no annotations
 *   infrastructure  a @Configuration class that builds it and registers it as a bean
 * </pre>
 *
 * <p>An explicit {@code @Bean} method is also more honest than an annotation would be: it is the one
 * place a reader can see what the policy is built from, and a profile or a conditional could choose
 * a different policy here without the domain or the services noticing.
 */
@Configuration
public class ReminderModuleConfiguration {

	/**
	 * Exposes the retry rules as a bean, built from {@code pingme.retry.*}.
	 *
	 * <p>{@code ReminderJobService} injects {@code RetryPolicy}, not {@code RetryProperties}. The
	 * service asks the policy questions — "can this retry?", "how long?" — and never sees a
	 * configuration object, so it cannot grow a dependency on where the answers came from.
	 */
	@Bean
	public RetryPolicy retryPolicy(RetryProperties properties) {
		return properties.toPolicy();
	}

}
