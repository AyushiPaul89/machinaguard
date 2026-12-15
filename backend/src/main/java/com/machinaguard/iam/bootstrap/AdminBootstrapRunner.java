package com.machinaguard.iam.bootstrap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.machinaguard.iam.domain.Role;
import com.machinaguard.iam.domain.User;
import com.machinaguard.iam.repo.UserRepository;
import com.machinaguard.tenancy.domain.Factory;
import com.machinaguard.tenancy.domain.Organization;
import com.machinaguard.tenancy.repo.FactoryRepository;
import com.machinaguard.tenancy.repo.OrganizationRepository;

/**
 * Creates the first organization, factory and administrator so the system can
 * be logged into at all.
 *
 * <p>Without this there is no way in. Registration is deliberately not public
 * -- this is a B2B product where accounts are created by an administrator --
 * which leaves the first administrator with nobody to create them. Every
 * endpoint works and is tested, and the application is still unusable.
 *
 * <p>Three properties make this safe to leave enabled:
 *
 * <ul>
 *   <li><b>It only acts on an empty user table.</b> Once one user exists this
 *       does nothing, so it cannot be used later to mint an administrator
 *       against a live system.
 *   <li><b>The password must be supplied.</b> No default, no generated value
 *       written to a log. A missing or too-short password skips the bootstrap
 *       with an explanation rather than inventing something weak.
 *   <li><b>It is idempotent.</b> Restarting the container repeatedly, as
 *       happens constantly in development, does not accumulate rows or fail.
 * </ul>
 *
 * <p>An HTTP bootstrap endpoint was the alternative. It was rejected because a
 * route that creates an administrator has to be disabled correctly in every
 * environment, and getting that wrong is silent. Startup configuration cannot
 * be reached by an attacker who has only network access.
 */
@Component
public class AdminBootstrapRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrapRunner.class);

    private final BootstrapProperties properties;
    private final OrganizationRepository organizations;
    private final FactoryRepository factories;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;

    public AdminBootstrapRunner(
            BootstrapProperties properties,
            OrganizationRepository organizations,
            FactoryRepository factories,
            UserRepository users,
            PasswordEncoder passwordEncoder) {
        this.properties = properties;
        this.organizations = organizations;
        this.factories = factories;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!properties.enabled()) {
            return;
        }

        if (users.count() > 0) {
            log.debug("Bootstrap skipped: users already exist");
            return;
        }

        if (!properties.hasUsablePassword()) {
            log.warn(
                    "No administrator exists and MG_BOOTSTRAP_ADMIN_PASSWORD is unset or shorter "
                            + "than {} characters, so none was created. Nobody can sign in. Set it "
                            + "and restart.",
                    BootstrapProperties.MIN_PASSWORD_LENGTH);
            return;
        }

        Organization organization =
                organizations.save(
                        new Organization(
                                properties.organizationName(), properties.organizationSlug()));

        Factory factory =
                factories.save(
                        new Factory(
                                organization,
                                properties.factoryCode(),
                                properties.factoryName()));

        User admin =
                new User(
                        organization,
                        properties.adminEmail(),
                        passwordEncoder.encode(properties.adminPassword()),
                        properties.adminFullName(),
                        Role.ADMIN);

        // New accounts default to INVITED, which cannot authenticate -- an
        // administrator normally activates them once the person sets their own
        // password. The first administrator has nobody to do that, so without
        // this the bootstrap creates an account that exists and cannot log in.
        admin.activate();
        admin.setDefaultFactoryId(factory.getId());

        users.save(admin);

        // The address is logged so the operator knows what to sign in with.
        // The password is never logged: application logs are routinely shipped
        // to aggregators and read by people who should not have it.
        log.info(
                "Created organization '{}' and administrator {} on an empty database",
                organization.getSlug(),
                admin.getEmail());
    }
}
