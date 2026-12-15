package com.machinaguard.assets.domain;

import java.time.Instant;
import java.util.UUID;

import com.machinaguard.tenancy.domain.Organization;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * A class of machine, such as CNC_MILL.
 *
 * <p>{@code organization} is nullable on purpose. A null organization is a
 * globally seeded type available to everyone; a non-null one is a type that a
 * particular customer added for equipment the seed does not cover. Without the
 * global rows every new tenant would start with an empty dropdown.
 */
@Entity
@Table(name = "machine_types")
public class MachineType {

    @Id
    @GeneratedValue
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "organization_id")
    private Organization organization;

    @Column(name = "code", nullable = false, length = 40)
    private String code;

    @Column(name = "name", nullable = false, length = 120)
    private String name;

    @Column(name = "description")
    private String description;

    @Column(name = "created_at", nullable = false, updatable = false, insertable = false)
    private Instant createdAt;

    protected MachineType() {}

    public UUID getId() {
        return id;
    }

    public Organization getOrganization() {
        return organization;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    /** True for the seeded types every tenant can use. */
    public boolean isGlobal() {
        return organization == null;
    }
}
