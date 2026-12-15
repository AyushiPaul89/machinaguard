package com.machinaguard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.machinaguard.iam.domain.Role;
import com.machinaguard.iam.domain.User;
import com.machinaguard.iam.domain.UserStatus;
import com.machinaguard.iam.repo.UserRepository;
import com.machinaguard.support.IntegrationTest;
import com.machinaguard.tenancy.domain.Organization;
import com.machinaguard.tenancy.repo.OrganizationRepository;

/**
 * End-to-end authentication behaviour, including the cases that matter for
 * security rather than only the happy path.
 */
@AutoConfigureMockMvc
class AuthIntegrationTest extends IntegrationTest {

    private static final String PASSWORD = "correct-horse-battery-staple";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private UserRepository users;
    @Autowired private OrganizationRepository organizations;
    @Autowired private PasswordEncoder passwordEncoder;

    @Transactional
    User createUser(String email, Role role, UserStatus status) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Organization organization =
                organizations.save(new Organization("Acme " + suffix, "acme-" + suffix));
        User user =
                new User(
                        organization,
                        email,
                        passwordEncoder.encode(PASSWORD),
                        "Test User",
                        role);
        user.setStatus(status);
        return users.save(user);
    }

    private String login(String email, String password) throws Exception {
        String body =
                mvc.perform(
                                post("/api/v1/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {"email":"%s","password":"%s"}"""
                                                        .formatted(email, password)))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return json.readTree(body).get("accessToken").asText();
    }

    // ------------------------------------------------------------------- login

    @Test
    @DisplayName("valid credentials return a token pair and the user")
    void loginSucceeds() throws Exception {
        String email = "meera-" + UUID.randomUUID() + "@acme.test";
        createUser(email, Role.PLANT_MANAGER, UserStatus.ACTIVE);

        mvc.perform(
                        post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"email":"%s","password":"%s"}""".formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.user.role").value("PLANT_MANAGER"))
                // The hash must never leave the server, under any key name.
                .andExpect(jsonPath("$.user.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.user.password").doesNotExist());
    }

    @Test
    @DisplayName("a wrong password and an unknown email are indistinguishable")
    void failedLoginsAreIndistinguishable() throws Exception {
        String email = "suresh-" + UUID.randomUUID() + "@acme.test";
        createUser(email, Role.MAINTENANCE_MANAGER, UserStatus.ACTIVE);

        String wrongPassword =
                mvc.perform(
                                post("/api/v1/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("""
                                                {"email":"%s","password":"wrong-password"}"""
                                                .formatted(email)))
                        .andExpect(status().isUnauthorized())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();

        String unknownEmail =
                mvc.perform(
                                post("/api/v1/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("""
                                                {"email":"nobody@acme.test","password":"wrong-password"}"""))
                        .andExpect(status().isUnauthorized())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();

        // Identical responses: a difference here lets anyone enumerate which
        // addresses are registered.
        assertThat(json.readTree(wrongPassword).get("code"))
                .isEqualTo(json.readTree(unknownEmail).get("code"));
    }

    @Test
    @DisplayName("a disabled account cannot sign in, and is not identified as disabled")
    void disabledAccountCannotLogIn() throws Exception {
        String email = "gone-" + UUID.randomUUID() + "@acme.test";
        createUser(email, Role.TECHNICIAN, UserStatus.DISABLED);

        mvc.perform(
                        post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"email":"%s","password":"%s"}""".formatted(email, PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    @DisplayName("an invited account cannot sign in until activated")
    void invitedAccountCannotLogIn() throws Exception {
        String email = "invited-" + UUID.randomUUID() + "@acme.test";
        createUser(email, Role.TECHNICIAN, UserStatus.INVITED);

        mvc.perform(
                        post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"email":"%s","password":"%s"}""".formatted(email, PASSWORD)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("malformed email is rejected as a validation error, not a 401")
    void malformedEmailIsValidationError() throws Exception {
        mvc.perform(
                        post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"email":"not-an-email","password":"whatever"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    @DisplayName("login is case-insensitive in the email")
    void loginIsCaseInsensitive() throws Exception {
        String email = "mixed-" + UUID.randomUUID() + "@acme.test";
        createUser(email, Role.PLANT_MANAGER, UserStatus.ACTIVE);

        // Addresses are stored lowercase and uq_users_email_lower enforces
        // uniqueness on lower(email), so a user who types their address with
        // capitals must still get in.
        mvc.perform(
                        post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"email":"%s","password":"%s"}"""
                                        .formatted(email.toUpperCase(java.util.Locale.ROOT), PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value(email));
    }

    // -------------------------------------------------------------- protected

    @Test
    @DisplayName("protected endpoints require a token")
    void protectedEndpointsRequireToken() throws Exception {
        mvc.perform(get("/api/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    @DisplayName("a valid token identifies the caller")
    void meReturnsTheCaller() throws Exception {
        String email = "arjun-" + UUID.randomUUID() + "@acme.test";
        createUser(email, Role.TECHNICIAN, UserStatus.ACTIVE);
        String token = login(email, PASSWORD);

        mvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.role").value("TECHNICIAN"));
    }

    @Test
    @DisplayName("a garbage token is rejected as unauthenticated")
    void garbageTokenRejected() throws Exception {
        mvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer not-a-real-token"))
                .andExpect(status().isUnauthorized());
    }

    // ----------------------------------------------------------------- refresh

    @Test
    @DisplayName("refreshing rotates the refresh token")
    void refreshRotates() throws Exception {
        String email = "rotate-" + UUID.randomUUID() + "@acme.test";
        createUser(email, Role.PLANT_MANAGER, UserStatus.ACTIVE);

        String loginBody =
                mvc.perform(
                                post("/api/v1/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("""
                                                {"email":"%s","password":"%s"}"""
                                                .formatted(email, PASSWORD)))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String firstRefresh = json.readTree(loginBody).get("refreshToken").asText();

        String refreshBody =
                mvc.perform(
                                post("/api/v1/auth/refresh")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("""
                                                {"refreshToken":"%s"}""".formatted(firstRefresh)))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();

        JsonNode refreshed = json.readTree(refreshBody);
        assertThat(refreshed.get("refreshToken").asText())
                .as("a refresh must issue a new token, not return the same one")
                .isNotEqualTo(firstRefresh);
        assertThat(refreshed.get("accessToken").asText()).isNotEmpty();
    }

    @Test
    @DisplayName("replaying a used refresh token terminates every session")
    void replayedRefreshTokenRevokesTheChain() throws Exception {
        String email = "stolen-" + UUID.randomUUID() + "@acme.test";
        createUser(email, Role.MAINTENANCE_MANAGER, UserStatus.ACTIVE);

        String loginBody =
                mvc.perform(
                                post("/api/v1/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("""
                                                {"email":"%s","password":"%s"}"""
                                                .formatted(email, PASSWORD)))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String original = json.readTree(loginBody).get("refreshToken").asText();

        // Legitimate rotation.
        String rotatedBody =
                mvc.perform(
                                post("/api/v1/auth/refresh")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("""
                                                {"refreshToken":"%s"}""".formatted(original)))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String rotated = json.readTree(rotatedBody).get("refreshToken").asText();

        // An attacker replays the original. This is the signal that it leaked.
        mvc.perform(
                        post("/api/v1/auth/refresh")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"refreshToken":"%s"}""".formatted(original)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("REFRESH_TOKEN_REUSED"));

        // The legitimate holder's current token is revoked too. We cannot tell
        // which party is the attacker, so both are forced to sign in again.
        mvc.perform(
                        post("/api/v1/auth/refresh")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"refreshToken":"%s"}""".formatted(rotated)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("logging out revokes refresh tokens")
    void logoutRevokesRefreshTokens() throws Exception {
        String email = "bye-" + UUID.randomUUID() + "@acme.test";
        createUser(email, Role.TECHNICIAN, UserStatus.ACTIVE);

        String loginBody =
                mvc.perform(
                                post("/api/v1/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("""
                                                {"email":"%s","password":"%s"}"""
                                                .formatted(email, PASSWORD)))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        JsonNode tokens = json.readTree(loginBody);

        mvc.perform(
                        post("/api/v1/auth/logout")
                                .header("Authorization", "Bearer " + tokens.get("accessToken").asText()))
                .andExpect(status().isNoContent());

        mvc.perform(
                        post("/api/v1/auth/refresh")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"refreshToken":"%s"}"""
                                        .formatted(tokens.get("refreshToken").asText())))
                .andExpect(status().isUnauthorized());
    }
}
