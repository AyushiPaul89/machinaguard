package com.machinaguard.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Base class for tests that need a database.
 *
 * <p>A real PostgreSQL container, not H2. H2's Postgres compatibility mode does
 * not implement JSONB operators, CITEXT, partial indexes or several of the
 * CHECK constraint forms this schema relies on. A test that passes on H2 and
 * fails on Postgres is worse than no test, because it creates false confidence
 * in exactly the constraints that protect data integrity.
 *
 * <p>The container is static, so one instance is reused across every test class
 * that extends this. Starting a fresh Postgres per class would add roughly two
 * seconds each and make the suite unpleasant to run often.
 */
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
public abstract class IntegrationTest {

    static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine")
                    .withDatabaseName("machinaguard_test")
                    .withUsername("test")
                    .withPassword("test")
                    .withReuse(true);

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void datasourceProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }
}
