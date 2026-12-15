package com.machinaguard;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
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
 * Machine registration, authorisation and tenant scoping.
 *
 * <p>Weighted toward the rules that are easy to get wrong and expensive when
 * wrong: who may register a machine, who may change its criticality, and
 * whether one customer can see or touch another's equipment.
 */
@AutoConfigureMockMvc
class MachineIntegrationTest extends IntegrationTest {

    private static final String PASSWORD = "correct-horse-battery-staple";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @Autowired private UserRepository users;
    @Autowired private OrganizationRepository organizations;
    @Autowired private FactoryRepository factories;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JdbcTemplate jdbc;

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

    private UUID cncMillTypeId() {
        return jdbc.queryForObject(
                "SELECT id FROM machine_types WHERE code = 'CNC_MILL' AND organization_id IS NULL",
                UUID.class);
    }

    private String createBody(Tenant tenant, String assetCode) {
        return """
                {"factoryId":"%s","machineTypeId":"%s","assetCode":"%s","name":"Haas VF-2",
                 "criticality":"HIGH","hourlyOutputValue":4200.00}"""
                .formatted(tenant.factory().getId(), cncMillTypeId(), assetCode);
    }

    private UUID createMachine(Tenant tenant, String assetCode) throws Exception {
        String body =
                mvc.perform(
                                post("/api/v1/machines")
                                        .header("Authorization", "Bearer " + tokenFor(tenant.user()))
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(createBody(tenant, assetCode)))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return UUID.fromString(json.readTree(body).get("id").asText());
    }

    // ------------------------------------------------------------ happy path

    @Test
    @DisplayName("a maintenance manager can register a machine")
    void registersMachine() throws Exception {
        Tenant tenant = createTenant(Role.MAINTENANCE_MANAGER);

        mvc.perform(
                        post("/api/v1/machines")
                                .header("Authorization", "Bearer " + tokenFor(tenant.user()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(createBody(tenant, "CNC-001")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.assetCode").value("CNC-001"))
                .andExpect(jsonPath("$.criticality").value("HIGH"))
                .andExpect(jsonPath("$.status").value("RUNNING"))
                .andExpect(jsonPath("$.machineTypeCode").value("CNC_MILL"));
    }

    @Test
    @DisplayName("asset codes are upper-cased so one machine cannot be registered twice")
    void assetCodesAreNormalised() throws Exception {
        Tenant tenant = createTenant(Role.MAINTENANCE_MANAGER);
        createMachine(tenant, "cnc-002");

        // Codes are read off physical labels and typed by hand. Without
        // normalising, "cnc-002" and "CNC-002" become two records for one
        // machine and the readings split across both.
        mvc.perform(
                        post("/api/v1/machines")
                                .header("Authorization", "Bearer " + tokenFor(tenant.user()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(createBody(tenant, "CNC-002")))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_ASSET_CODE"));
    }

    @Test
    @DisplayName("two tenants may both use the same asset code")
    void assetCodesAreScopedPerTenant() throws Exception {
        Tenant a = createTenant(Role.MAINTENANCE_MANAGER);
        Tenant b = createTenant(Role.MAINTENANCE_MANAGER);

        createMachine(a, "CNC-100");

        // Global uniqueness would leak the existence of other tenants' assets
        // through conflict errors, and is wrong on its own terms: every
        // factory numbers its machines from one.
        mvc.perform(
                        post("/api/v1/machines")
                                .header("Authorization", "Bearer " + tokenFor(b.user()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(createBody(b, "CNC-100")))
                .andExpect(status().isCreated());
    }

    // ---------------------------------------------------------- authorisation

    @Test
    @DisplayName("a technician cannot register a machine")
    void technicianCannotRegister() throws Exception {
        Tenant tenant = createTenant(Role.TECHNICIAN);

        mvc.perform(
                        post("/api/v1/machines")
                                .header("Authorization", "Bearer " + tokenFor(tenant.user()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(createBody(tenant, "CNC-200")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("a plant manager cannot edit the machine record")
    void plantManagerCannotEditRecord() throws Exception {
        Tenant admin = createTenant(Role.ADMIN);
        UUID machineId = createMachine(admin, "CNC-300");

        Tenant pm = createTenant(Role.PLANT_MANAGER);
        // Different tenant, so this would be 404 for scoping reasons too; the
        // same-tenant case is covered by plantManagerMayChangeCriticality.
        mvc.perform(
                        patch("/api/v1/machines/" + machineId)
                                .header("Authorization", "Bearer " + tokenFor(pm.user()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"name":"Renamed"}"""))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("a plant manager may change criticality but not the rest of the record")
    void plantManagerMayChangeCriticality() throws Exception {
        Tenant tenant = createTenant(Role.ADMIN);
        UUID machineId = createMachine(tenant, "CNC-400");

        User plantManager =
                new User(
                        tenant.organization(),
                        "pm-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test",
                        passwordEncoder.encode(PASSWORD),
                        "Plant Manager",
                        Role.PLANT_MANAGER);
        plantManager.setStatus(UserStatus.ACTIVE);
        users.save(plantManager);

        // Criticality is a business judgement about output value, so the Plant
        // Manager owns it even though they cannot touch anything else here.
        mvc.perform(
                        patch("/api/v1/machines/" + machineId + "/criticality")
                                .header("Authorization", "Bearer " + tokenFor(plantManager))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"criticality":"CRITICAL"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.criticality").value("CRITICAL"));

        mvc.perform(
                        patch("/api/v1/machines/" + machineId)
                                .header("Authorization", "Bearer " + tokenFor(plantManager))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"name":"Renamed by plant manager"}"""))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("a technician cannot change criticality")
    void technicianCannotChangeCriticality() throws Exception {
        Tenant tenant = createTenant(Role.ADMIN);
        UUID machineId = createMachine(tenant, "CNC-450");

        User technician =
                new User(
                        tenant.organization(),
                        "tech-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test",
                        passwordEncoder.encode(PASSWORD),
                        "Technician",
                        Role.TECHNICIAN);
        technician.setStatus(UserStatus.ACTIVE);
        users.save(technician);

        mvc.perform(
                        patch("/api/v1/machines/" + machineId + "/criticality")
                                .header("Authorization", "Bearer " + tokenFor(technician))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"criticality":"LOW"}"""))
                .andExpect(status().isForbidden());
    }

    // -------------------------------------------------------- tenant scoping

    @Test
    @DisplayName("another tenant's machine returns 404, never 403")
    void crossTenantReadReturnsNotFound() throws Exception {
        Tenant a = createTenant(Role.ADMIN);
        Tenant b = createTenant(Role.ADMIN);
        UUID machineId = createMachine(b, "CNC-500");

        mvc.perform(
                        get("/api/v1/machines/" + machineId)
                                .header("Authorization", "Bearer " + tokenFor(a.user())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    @DisplayName("a machine cannot be attached to another tenant's factory")
    void cannotAttachToForeignFactory() throws Exception {
        Tenant a = createTenant(Role.ADMIN);
        Tenant b = createTenant(Role.ADMIN);

        String body = """
                {"factoryId":"%s","machineTypeId":"%s","assetCode":"CNC-600","name":"Smuggled"}"""
                .formatted(b.factory().getId(), cncMillTypeId());

        mvc.perform(
                        post("/api/v1/machines")
                                .header("Authorization", "Bearer " + tokenFor(a.user()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isNotFound());
    }

    // ------------------------------------------------------- decommissioning

    @Test
    @DisplayName("decommissioning keeps the row so history survives")
    void decommissionPreservesTheRecord() throws Exception {
        Tenant tenant = createTenant(Role.MAINTENANCE_MANAGER);
        UUID machineId = createMachine(tenant, "CNC-700");

        mvc.perform(
                        delete("/api/v1/machines/" + machineId)
                                .header("Authorization", "Bearer " + tokenFor(tenant.user())))
                .andExpect(status().isNoContent());

        // Readings, alerts and work orders reference this machine. Deleting it
        // would take the maintenance history with it, which is the asset the
        // product is built around.
        mvc.perform(
                        get("/api/v1/machines/" + machineId)
                                .header("Authorization", "Bearer " + tokenFor(tenant.user())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DECOMMISSIONED"));
    }

    // ------------------------------------------------------------ validation

    @Test
    @DisplayName("a negative output value is rejected")
    void rejectsNegativeOutputValue() throws Exception {
        Tenant tenant = createTenant(Role.MAINTENANCE_MANAGER);

        String body = """
                {"factoryId":"%s","machineTypeId":"%s","assetCode":"CNC-800","name":"Bad",
                 "hourlyOutputValue":-5.00}"""
                .formatted(tenant.factory().getId(), cncMillTypeId());

        mvc.perform(
                        post("/api/v1/machines")
                                .header("Authorization", "Bearer " + tokenFor(tenant.user()))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    @DisplayName("machine types list the global seeds")
    void machineTypesAreAvailable() throws Exception {
        Tenant tenant = createTenant(Role.TECHNICIAN);

        mvc.perform(
                        get("/api/v1/machine-types")
                                .header("Authorization", "Bearer " + tokenFor(tenant.user())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].global").value(true));
    }
}
