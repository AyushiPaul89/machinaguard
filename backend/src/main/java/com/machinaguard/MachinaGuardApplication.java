package com.machinaguard;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * MachinaGuard backend.
 *
 * <p>A modular monolith: one deployable artifact, with enforced internal module
 * boundaries. See {@code docs/adr/0001-modular-monolith.md} for the reasoning,
 * and {@code docs/ARCHITECTURE.md} section B for the module map.
 *
 * <p>Modules communicate only through each other's {@code service} interfaces,
 * or asynchronously via Spring application events. No module reaches into
 * another's {@code repo} or {@code domain} package.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class MachinaGuardApplication {

    public static void main(String[] args) {
        SpringApplication.run(MachinaGuardApplication.class, args);
    }
}
