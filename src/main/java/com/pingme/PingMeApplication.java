package com.pingme;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Entry point for the PingMe modular monolith.
 *
 * <p>Stage 1 — {@code @SpringBootApplication} enables component scanning, auto-configuration and
 * the embedded web server. {@link #main(String[])} hands control to Spring Boot, which builds the
 * application context: the container that wires controllers to services, services to ports, and
 * ports to adapters.
 *
 * <p>Stage 5 — {@code @EnableScheduling} turns on one scheduler for the process. Reminders stay
 * rows in PostgreSQL and the scheduler claims due rows; there is no cron job per user.
 * {@code @ConfigurationPropertiesScan} binds {@code pingme.scheduler.*}, {@code pingme.worker.*}
 * and {@code pingme.retry.*} at startup, failing fast on a bad value.
 *
 * <p>Stage 9 — This class sits in the root package, above the modules, and that position is
 * deliberate: component scanning starts here and reaches {@code user}, {@code reminder},
 * {@code notification}, {@code audit} and {@code shared} without any package being named. It is the
 * one class that is allowed to know the whole application exists. See
 * {@code package-info.java} in this package for the module map and the dependency rule they follow.
 */
@SpringBootApplication
@EnableScheduling
@ConfigurationPropertiesScan
public class PingMeApplication {

	public static void main(String[] args) {
		SpringApplication.run(PingMeApplication.class, args);
	}

}
