package com.machinaguard;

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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.machinaguard.iam.domain.Role;
import com.machinaguard.iam.domain.User;
import com.machinaguard.iam.domain.UserStatus;
import com.machinaguard.iam.repo.UserRepository;
import com.machinaguard.support.IntegrationTest;
import com.machinaguard.tenancy.domain.Factory;
import com.machinaguard.tenancy.domain.Organization;
import com.machinaguard.tenancy.repo.FactoryRepository;
import com.machinaguard.tenancy.repo.OrganizationRepository;

/**
 * Tenant isolation and role enforcement.
 *
 * <p>These are the tests that would catch the two failures with the worst
 * consequences in a multi-tenant product: one customer reading another
 * customer's data, and a role performing an action it should not be able to.
 */
@AutoConfigureMockMvc
class TenantIsolationIntegrationTest extends IntegrationTest {

    private static final String PASSWORD = "correct-horse-battery-staple";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private UserRepository users;
    @Autowired private OrganizationRepository organizations;
    @Autowired private FactoryRepository factories;
    @Autowired private PasswordEncoder passwordEncoder;

    private record Tenant(Organization organization, User user, Factory factory) {}

    @Transactional
    Tenant createTenant(Role role) {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        Organization organization =
                organizations.save(new Organization("Org " + suffix, "org-" + suffix));
        User user =
                new User(
                        organization,
                        "user-" + suffix + "@example.test",
                        passwordEncoder.encode(PASSWORD),
                        "User " + suffix,
                        role);
        user.setStatus(UserStatus.ACTIVE);
        users.save(user);
        Factory factory =
                factories.save(new Factory(organization, "PLANT-A", "Plant A " + suffix));
        return new Tenant(organization, user, factory);
    }

    private String tokenFor(User user) throws Exception {
        String body =
                mvc.perform(
                                post("/api/v1/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("""
                                                {"email":"%s","password":"%s"}"""
                                                .formatted(user.getEmail(), PASSWORD)))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return json.readTree(body).get("accessToken").asText();
    }

    // ------------------------------------------------------- tenant isolation

    @Test
    @DisplayName("another tenant's factory returns 404, never 403")
    void crossTenantReadReturnsNotFound() throws Exception {
        Tenant a = createTenant(Role.ADMIN);
        Tenant b = createTenant(Role.ADMIN);

        // 403 would confirm the resource exists, which leaks across tenants.
        // 404 reveals nothing -- see docs/PERMISSION_MATRIX.md rule 0.
        mvc.perform(
                        get("/api/v1/factories/" + b.factory().getId())
                                .header("Authorization", "Bearer " + tokenFor(a.user())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    @DisplayName("listing returns only the caller's own factories")
    void listIsScopedToCallersOrganization() throws Exception {
        Tenant a = createTenant(Role.PLANT_MANAGER);
        createTenant(Role.PLANT_MANAGER); // a second tenant whose data must not appear

        mvc.perform(
                        get("/api/v1/factories")
                                .header("Authorization", "Bearer " + tokenFor(a.user())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(a.factory().getId().toString()));
    }

    @Test
    @DisplayName("a caller can read their own factory")
    void ownFactoryIsReadable() throws Exception {
        Tenant a = createTenant(Role.MAINTENANCE_MANAGER);

        mvc.perform(
                        get("/api/v1/factories/" + a.factory().getId())
                                .header("Authorization", "Bearer " + tokenFor(a.user())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("PLANT-A"));
    }

    // -------------------------------------------------------- role enforcement

    @Test
    @DisplayName("a technician may not create a factory")
    void technicianCannotCreateFactory() throws Exception {
        Tenant tenant = createTenant(Role.TECHNICIAN);

        mvc.perform(
                        post("/api/v1/factories")
                                .header("Authorization", "Bearer " + tokenFor(tenant.user()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"code":"PLANT-B","name":"Plant B"}"""))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    @DisplayName("a plant manager may not create a factory")
    void plantManagerCannotCreateFactory() throws Exception {
        Tenant tenant = createTenant(Role.PLANT_MANAGER);

        mvc.perform(
                        post("/api/v1/factories")
                                .header("Authorization", "Bearer " + tokenFor(tenant.user()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"code":"PLANT-C","name":"Plant C"}"""))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("an admin may create a factory, in their own organization only")
    void adminCanCreateFactory() throws Exception {
        Tenant tenant = createTenant(Role.ADMIN);

        mvc.perform(
                        post("/api/v1/factories")
                                .header("Authorization", "Bearer " + tokenFor(tenant.user()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"code":"PLANT-NEW","name":"New Plant"}"""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("PLANT-NEW"));
    }

    @Test
    @DisplayName("a duplicate factory code within one organization is a conflict")
    void duplicateCodeWithinOrganizationConflicts() throws Exception {
        Tenant tenant = createTenant(Role.ADMIN);

        mvc.perform(
                        post("/api/v1/factories")
                                .header("Authorization", "Bearer " + tokenFor(tenant.user()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"code":"PLANT-A","name":"Duplicate"}"""))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_FACTORY_CODE"));
    }

    @Test
    @DisplayName("invalid factory codes are rejected with field detail")
    void invalidCodeRejected() throws Exception {
        Tenant tenant = createTenant(Role.ADMIN);

        mvc.perform(
                        post("/api/v1/factories")
                                .header("Authorization", "Bearer " + tokenFor(tenant.user()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"code":"lower case!","name":"Bad Code"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fields.code").isNotEmpty());
    }
}
