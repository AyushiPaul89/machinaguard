package com.machinaguard;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.machinaguard.iam.bootstrap.AdminBootstrapRunner;
import com.machinaguard.iam.bootstrap.BootstrapProperties;
import com.machinaguard.iam.domain.Role;
import com.machinaguard.iam.domain.User;
import com.machinaguard.iam.repo.UserRepository;
import com.machinaguard.support.IntegrationTest;
import com.machinaguard.tenancy.repo.FactoryRepository;
import com.machinaguard.tenancy.repo.OrganizationRepository;

/**
 * The bootstrap is the only way into a fresh deployment, so its guard rails
 * matter more than its happy path. These assert that it cannot be used to mint
 * an administrator against a system that already has users, and that it never
 * invents a password when none was supplied.
 */
class BootstrapIntegrationTest extends IntegrationTest {

    private static final String STRONG_PASSWORD = "demo-password-not-a-default";

    @Autowired private OrganizationRepository organizations;
    @Autowired private FactoryRepository factories;
    @Autowired private UserRepository users;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JdbcTemplate jdbc;

    /**
     * The suite shares one database and this class needs to observe behaviour
     * on an empty one, so it clears the tenant tables rather than assuming an
     * order the other classes do not guarantee.
     */
    @BeforeEach
    void emptyTheDatabase() {
        // Row-wise DELETE in dependency order, not TRUNCATE ... CASCADE.
        // TRUNCATE CASCADE empties every table holding a foreign key to the
        // target regardless of which rows actually reference it, which would
        // wipe the globally seeded machine_types that other test classes look
        // up by code -- a failure that would appear in those classes and point
        // nowhere near this one.
        jdbc.execute("DELETE FROM machines");
        jdbc.execute("DELETE FROM users");
        jdbc.execute("DELETE FROM factories");
        jdbc.execute("DELETE FROM organizations");
    }

    private AdminBootstrapRunner runnerWith(String password) {
        BootstrapProperties properties =
                new BootstrapProperties(
                        true, "Acme Manufacturing", "acme", "Main Plant", "PLANT-1",
                        "admin@acme.test", "Acme Administrator", password);
        return new AdminBootstrapRunner(
                properties, organizations, factories, users, passwordEncoder);
    }

    @Test
    @DisplayName("creates a usable administrator on an empty database")
    void createsAdministratorOnEmptyDatabase() {
        runnerWith(STRONG_PASSWORD).run(null);

        Optional<User> admin = users.findByEmailWithOrganization("admin@acme.test");
        assertThat(admin).isPresent();
        assertThat(admin.get().getRole()).isEqualTo(Role.ADMIN);
        assertThat(admin.get().canAuthenticate()).isTrue();

        // The stored hash must verify against the configured password, which is
        // what makes the account actually usable rather than merely present.
        assertThat(passwordEncoder.matches(STRONG_PASSWORD, admin.get().getPasswordHash())).isTrue();

        assertThat(organizations.existsBySlug("acme")).isTrue();
        assertThat(factories.findAllByOrganization_IdOrderByNameAsc(
                        admin.get().getOrganization().getId()))
                .hasSize(1);
    }

    @Test
    @DisplayName("does nothing when any user already exists")
    void doesNothingWhenUsersExist() {
        runnerWith(STRONG_PASSWORD).run(null);
        long after = users.count();
        assertThat(after).isOne();

        // The important guarantee: this cannot be re-run against a live system
        // to add an administrator, whatever the configuration says.
        runnerWith("a-different-password-entirely").run(null);

        assertThat(users.count()).isEqualTo(after);
        assertThat(passwordEncoder.matches(
                        STRONG_PASSWORD,
                        users.findByEmailWithOrganization("admin@acme.test")
                                .orElseThrow()
                                .getPasswordHash()))
                .isTrue();
    }

    @Test
    @DisplayName("creates nothing when no password is configured")
    void refusesMissingPassword() {
        runnerWith(null).run(null);
        assertThat(users.count()).isZero();
        assertThat(organizations.existsBySlug("acme")).isFalse();
    }

    @Test
    @DisplayName("creates nothing when the password is too short")
    void refusesShortPassword() {
        // A weak administrator password on an internet-reachable deployment is
        // worse than no administrator at all, because nobody notices it.
        runnerWith("short").run(null);
        assertThat(users.count()).isZero();
    }

    @Test
    @DisplayName("is disabled by configuration")
    void respectsDisabledFlag() {
        BootstrapProperties disabled =
                new BootstrapProperties(
                        false, null, null, null, null, null, null, STRONG_PASSWORD);
        new AdminBootstrapRunner(disabled, organizations, factories, users, passwordEncoder)
                .run(null);

        assertThat(users.count()).isZero();
    }
}
