package com.machinaguard.iam.bootstrap;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * First-run administrator settings.
 *
 * <p>There is deliberately no default password. A seed migration that inserts
 * a known credential is the single most common way a project of this kind
 * ships an open door: the row is committed to git, survives every deployment,
 * and nobody remembers it is there. If no password is supplied the bootstrap
 * logs why it is skipping and creates nothing.
 */
@ConfigurationProperties(prefix = "machinaguard.bootstrap")
public record BootstrapProperties(
        boolean enabled,
        String organizationName,
        String organizationSlug,
        String factoryName,
        String factoryCode,
        String adminEmail,
        String adminFullName,
        String adminPassword) {

    /** Short enough to type during a demo, long enough not to be guessable. */
    public static final int MIN_PASSWORD_LENGTH = 12;

    public BootstrapProperties {
        organizationName = blankTo(organizationName, "MachinaGuard Demo Manufacturing");
        organizationSlug = blankTo(organizationSlug, "demo");
        factoryName = blankTo(factoryName, "Main Plant");
        factoryCode = blankTo(factoryCode, "PLANT-1");
        adminEmail = blankTo(adminEmail, "admin@machinaguard.local");
        adminFullName = blankTo(adminFullName, "System Administrator");
    }

    private static String blankTo(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    public boolean hasUsablePassword() {
        return adminPassword != null && adminPassword.length() >= MIN_PASSWORD_LENGTH;
    }
}
