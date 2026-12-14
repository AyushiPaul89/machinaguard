package com.machinaguard.iam.domain;

/**
 * Roles, ordered loosely by breadth of access.
 *
 * <p>Stored as the enum name in a VARCHAR column with a CHECK constraint, not
 * as an ordinal. Ordinals break silently the moment a value is inserted in the
 * middle of the enum, and the stored data becomes unreadable without the code.
 *
 * <p>Spring Security expects authorities prefixed with {@code ROLE_}; the
 * prefix lives here rather than being scattered through {@code @PreAuthorize}
 * expressions.
 */
public enum Role {

    /** Manages users, machines and organization settings. Not a superuser across tenants. */
    ADMIN,

    /** Sees everything in the plant, approves work, owns the production view. */
    PLANT_MANAGER,

    /** Triages alerts, creates and assigns work orders. */
    MAINTENANCE_MANAGER,

    /** Executes assigned work and records outcomes. Reads only what is assigned. */
    TECHNICIAN;

    public String authority() {
        return "ROLE_" + name();
    }
}
