package com.machinaguard.iam.domain;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import com.machinaguard.common.audit.Auditable;
import com.machinaguard.tenancy.domain.Organization;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "users")
public class User extends Auditable {

    @Id
    @GeneratedValue
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;

    @Column(name = "email", nullable = false, length = 255, unique = true)
    private String email;

    /**
     * BCrypt hash. Never logged, never serialised -- there is deliberately no
     * getter returning this on any DTO.
     */
    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(name = "full_name", nullable = false, length = 120)
    private String fullName;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 30)
    private Role role;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private UserStatus status = UserStatus.INVITED;

    @Column(name = "default_factory_id")
    private UUID defaultFactoryId;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    protected User() {}

    public User(Organization organization, String email, String passwordHash, String fullName,
                Role role) {
        this.organization = organization;
        this.email = normaliseEmail(email);
        this.passwordHash = passwordHash;
        this.fullName = fullName;
        this.role = role;
    }

    /** Lowercase, so it matches uq_users_email_lower. */
    public static String normaliseEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * Moves the account from INVITED to ACTIVE.
     *
     * <p>New users default to INVITED because an administrator creates the
     * account before the person has set a password of their own. The first
     * administrator is the exception: there is nobody above them to activate
     * the account, so the bootstrap activates it directly.
     */
    public void activate() {
        this.status = UserStatus.ACTIVE;
    }

    public boolean canAuthenticate() {
        return status == UserStatus.ACTIVE;
    }

    public void recordLogin(Instant at) {
        this.lastLoginAt = at;
    }

    public UUID getId() {
        return id;
    }

    public Organization getOrganization() {
        return organization;
    }

    public UUID getOrganizationId() {
        return organization.getId();
    }

    public String getEmail() {
        return email;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public void setPasswordHash(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public Role getRole() {
        return role;
    }

    public void setRole(Role role) {
        this.role = role;
    }

    public UserStatus getStatus() {
        return status;
    }

    public void setStatus(UserStatus status) {
        this.status = status;
    }

    public UUID getDefaultFactoryId() {
        return defaultFactoryId;
    }

    public void setDefaultFactoryId(UUID defaultFactoryId) {
        this.defaultFactoryId = defaultFactoryId;
    }

    public Instant getLastLoginAt() {
        return lastLoginAt;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof User that)) {
            return false;
        }
        return id != null && id.equals(that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }

    /** Never include the hash. */
    @Override
    public String toString() {
        return "User[id=%s, email=%s, role=%s]".formatted(id, email, role);
    }
}
