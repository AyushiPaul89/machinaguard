package com.machinaguard.tenancy.domain;

import java.util.Objects;
import java.util.UUID;

import com.machinaguard.common.audit.Auditable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** A customer. The root of every tenant-scoped query. */
@Entity
@Table(name = "organizations")
public class Organization extends Auditable {

    @Id
    @GeneratedValue
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @Column(name = "slug", nullable = false, length = 60, unique = true)
    private String slug;

    @Column(name = "status", nullable = false, length = 20)
    private String status = "ACTIVE";

    protected Organization() {}

    public Organization(String name, String slug) {
        this.name = name;
        this.slug = slug;
    }

    public UUID getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getSlug() {
        return slug;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    /**
     * Identity by primary key only.
     *
     * <p>Using business fields in {@code equals} breaks as soon as one of them
     * is edited, and using a Lombok-generated {@code equals} over all fields
     * triggers lazy loading of every association.
     */
    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Organization that)) {
            return false;
        }
        return id != null && id.equals(that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}
