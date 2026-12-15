package com.machinaguard;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.machinaguard.iam.domain.Role;
import com.machinaguard.iam.domain.User;
import com.machinaguard.iam.security.AuthenticatedUser;
import com.machinaguard.iam.security.JwtProperties;
import com.machinaguard.iam.security.JwtService;
import com.machinaguard.tenancy.domain.Organization;

/**
 * Token issuance and verification. A plain unit test -- no Spring context, so
 * it runs in milliseconds and can be run constantly while working.
 */
class JwtServiceTest {

    private static final String SECRET = "unit-test-secret-at-least-32-characters-long";

    private static JwtService service(String secret, Duration ttl) {
        return new JwtService(new JwtProperties(secret, ttl, Duration.ofDays(7), "machinaguard"));
    }

    private static User user(UUID userId, UUID orgId, Role role) {
        Organization organization = new Organization("Acme Manufacturing", "acme");
        setField(organization, "id", orgId);
        User user = new User(organization, "meera@acme.test", "hash", "Meera Iyer", role);
        setField(user, "id", userId);
        return user;
    }

    /** Ids are database-generated, so tests must set them directly. */
    private static void setField(Object target, String name, Object value) {
        try {
            var field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Test
    @DisplayName("a freshly issued token verifies and carries the tenant")
    void roundTrip() {
        UUID userId = UUID.randomUUID();
        UUID orgId = UUID.randomUUID();
        JwtService jwt = service(SECRET, Duration.ofMinutes(15));

        String token = jwt.issueAccessToken(user(userId, orgId, Role.PLANT_MANAGER), Instant.now());
        AuthenticatedUser caller = jwt.verify(token).orElseThrow();

        assertThat(caller.userId()).isEqualTo(userId);
        assertThat(caller.role()).isEqualTo(Role.PLANT_MANAGER);
        // The organization id must survive the round trip -- every tenant-scoped
        // query depends on this claim rather than on a request parameter.
        assertThat(caller.organizationId()).isEqualTo(orgId);
    }

    @Test
    @DisplayName("an expired token is rejected")
    void expiredTokenRejected() {
        JwtService jwt = service(SECRET, Duration.ofMinutes(15));
        String token =
                jwt.issueAccessToken(
                        user(UUID.randomUUID(), UUID.randomUUID(), Role.TECHNICIAN),
                        Instant.now().minus(Duration.ofHours(2)));

        assertThat(jwt.verify(token)).isEmpty();
    }

    @Test
    @DisplayName("a token signed with a different secret is rejected")
    void wrongSignatureRejected() {
        String token =
                service(SECRET, Duration.ofMinutes(15))
                        .issueAccessToken(
                                user(UUID.randomUUID(), UUID.randomUUID(), Role.ADMIN),
                                Instant.now());

        JwtService other = service("a-completely-different-secret-also-32-chars", Duration.ofMinutes(15));
        assertThat(other.verify(token)).isEmpty();
    }

    @Test
    @DisplayName("a tampered payload is rejected")
    void tamperedTokenRejected() {
        JwtService jwt = service(SECRET, Duration.ofMinutes(15));
        String token =
                jwt.issueAccessToken(
                        user(UUID.randomUUID(), UUID.randomUUID(), Role.TECHNICIAN), Instant.now());

        // Flip a character in the payload segment. Without signature
        // verification this would be a trivial privilege escalation.
        String[] parts = token.split("\\.");
        char[] payload = parts[1].toCharArray();
        payload[5] = payload[5] == 'A' ? 'B' : 'A';
        String tampered = parts[0] + "." + new String(payload) + "." + parts[2];

        assertThat(jwt.verify(tampered)).isEmpty();
    }

    @Test
    @DisplayName("garbage is rejected without throwing")
    void garbageRejected() {
        JwtService jwt = service(SECRET, Duration.ofMinutes(15));
        assertThat(jwt.verify("not-a-token")).isEmpty();
        assertThat(jwt.verify("")).isEmpty();
        assertThat(jwt.verify("a.b.c")).isEmpty();
    }
}
