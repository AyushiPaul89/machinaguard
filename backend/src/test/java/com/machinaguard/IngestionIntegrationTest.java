package com.machinaguard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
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
 * Ingestion.
 *
 * <p>The test that earns its place is uploadingTwiceDoesNotDoubleCount.
 * Operators re-send files constantly -- a gateway retries after a timeout,
 * somebody is unsure whether yesterday's upload worked -- and an ingestion path
 * that double-counts turns a harmless retry into a corrupted trend, then a
 * false anomaly, then a wasted callout. Nothing about that failure is visible
 * until a technician drives to a healthy machine.
 */
@AutoConfigureMockMvc
class IngestionIntegrationTest extends IntegrationTest {

    private static final String PASSWORD = "correct-horse-battery-staple";

    private static final String CSV =
            """
            timestamp,sensor_code,value,quality
            2026-03-14T10:00:00Z,TEMPERATURE,62.4,100
            2026-03-14T10:00:05Z,TEMPERATURE,62.6,100
            2026-03-14T10:00:10Z,VIBRATION_RMS,2.05,100
            """;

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

    private UUID createMachine(Tenant tenant) throws Exception {
        UUID typeId =
                jdbc.queryForObject(
                        "SELECT id FROM machine_types WHERE code = 'CNC_MILL' "
                                + "AND organization_id IS NULL",
                        UUID.class);
        String body =
                mvc.perform(
                                post("/api/v1/machines")
                                        .header(
                                                "Authorization",
                                                "Bearer " + tokenFor(tenant.user()))
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("""
                                                {"factoryId":"%s","machineTypeId":"%s",
                                                 "assetCode":"CNC-%s","name":"Haas VF-2"}"""
                                                .formatted(
                                                        tenant.factory().getId(),
                                                        typeId,
                                                        UUID.randomUUID()
                                                                .toString()
                                                                .substring(0, 6))))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return UUID.fromString(json.readTree(body).get("id").asText());
    }

    private MockMultipartFile csv(String content) {
        return new MockMultipartFile(
                "file", "readings.csv", "text/csv", content.getBytes(StandardCharsets.UTF_8));
    }

    private long readingCount(UUID machineId) {
        Long count =
                jdbc.queryForObject(
                        "SELECT count(*) FROM sensor_readings WHERE machine_id = ?",
                        Long.class,
                        machineId);
        return count == null ? 0 : count;
    }

    // --------------------------------------------------------------- upload

    @Test
    @DisplayName("a CSV upload stores its readings")
    void uploadStoresReadings() throws Exception {
        Tenant tenant = createTenant(Role.MAINTENANCE_MANAGER);
        UUID machineId = createMachine(tenant);

        mvc.perform(
                        multipart("/api/v1/machines/" + machineId + "/readings/upload")
                                .file(csv(CSV))
                                .header("Authorization", "Bearer " + tokenFor(tenant.user())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRows").value(3))
                .andExpect(jsonPath("$.acceptedRows").value(3))
                .andExpect(jsonPath("$.duplicateRows").value(0))
                .andExpect(jsonPath("$.rejectedRows").value(0))
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        assertThat(readingCount(machineId)).isEqualTo(3);
    }

    @Test
    @DisplayName("uploading the same file twice does not double-count")
    void uploadingTwiceDoesNotDoubleCount() throws Exception {
        Tenant tenant = createTenant(Role.MAINTENANCE_MANAGER);
        UUID machineId = createMachine(tenant);
        String token = tokenFor(tenant.user());

        mvc.perform(
                        multipart("/api/v1/machines/" + machineId + "/readings/upload")
                                .file(csv(CSV))
                                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        // The second upload must insert nothing and say so. Reporting the rows
        // as duplicates rather than rejections matters: a re-upload is the
        // system working, not the operator making a mistake.
        mvc.perform(
                        multipart("/api/v1/machines/" + machineId + "/readings/upload")
                                .file(csv(CSV))
                                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acceptedRows").value(0))
                .andExpect(jsonPath("$.duplicateRows").value(3))
                .andExpect(jsonPath("$.rejectedRows").value(0));

        assertThat(readingCount(machineId)).isEqualTo(3);
    }

    @Test
    @DisplayName("column order is read from the header, not assumed")
    void columnOrderIsReadFromHeader() throws Exception {
        Tenant tenant = createTenant(Role.MAINTENANCE_MANAGER);
        UUID machineId = createMachine(tenant);

        // Historians export columns in whatever order they please. Assuming
        // position would silently store temperature values as vibration, which
        // is not detectably wrong afterwards.
        String reordered =
                """
                value,timestamp,sensor_code
                62.4,2026-03-14T11:00:00Z,TEMPERATURE
                """;

        mvc.perform(
                        multipart("/api/v1/machines/" + machineId + "/readings/upload")
                                .file(csv(reordered))
                                .header("Authorization", "Bearer " + tokenFor(tenant.user())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acceptedRows").value(1));

        Double stored =
                jdbc.queryForObject(
                        "SELECT value FROM sensor_readings WHERE machine_id = ? "
                                + "AND sensor_code = 'TEMPERATURE'",
                        Double.class,
                        machineId);
        assertThat(stored).isEqualTo(62.4);
    }

    @Test
    @DisplayName("malformed rows are skipped and reported, not fatal")
    void malformedRowsAreReported() throws Exception {
        Tenant tenant = createTenant(Role.MAINTENANCE_MANAGER);
        UUID machineId = createMachine(tenant);

        String mixed =
                """
                timestamp,sensor_code,value
                2026-03-14T12:00:00Z,TEMPERATURE,63.1
                14/03/2026,TEMPERATURE,63.2
                2026-03-14T12:00:10Z,TEMPERATURE,not-a-number
                2026-03-14T12:00:15Z,TEMPERATURE,63.4
                """;

        // A 50,000-row export with three bad rows should load the other 49,997
        // and say what happened. Rejecting the file wholesale means the
        // operator cannot get their data in at all.
        mvc.perform(
                        multipart("/api/v1/machines/" + machineId + "/readings/upload")
                                .file(csv(mixed))
                                .header("Authorization", "Bearer " + tokenFor(tenant.user())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRows").value(4))
                .andExpect(jsonPath("$.acceptedRows").value(2))
                .andExpect(jsonPath("$.rejectedRows").value(2))
                .andExpect(jsonPath("$.errors.length()").value(2));
    }

    @Test
    @DisplayName("a missing required column names what is missing and what was found")
    void missingColumnsAreNamed() throws Exception {
        Tenant tenant = createTenant(Role.MAINTENANCE_MANAGER);
        UUID machineId = createMachine(tenant);

        mvc.perform(
                        multipart("/api/v1/machines/" + machineId + "/readings/upload")
                                .file(csv("time,sensor,reading\n2026-03-14T10:00:00Z,T,1.0\n"))
                                .header("Authorization", "Bearer " + tokenFor(tenant.user())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MISSING_COLUMNS"));
    }

    @Test
    @DisplayName("an unknown sensor code is rejected rather than stored")
    void unknownSensorCodeIsRejected() throws Exception {
        Tenant tenant = createTenant(Role.MAINTENANCE_MANAGER);
        UUID machineId = createMachine(tenant);

        // A typo would otherwise create a sensor nobody configured: no unit, no
        // thresholds, never triggers anything, and the machine looks fine.
        mvc.perform(
                        multipart("/api/v1/machines/" + machineId + "/readings/upload")
                                .file(
                                        csv(
                                                "timestamp,sensor_code,value\n"
                                                        + "2026-03-14T10:00:00Z,TEMPRATURE,62.4\n"))
                                .header("Authorization", "Bearer " + tokenFor(tenant.user())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acceptedRows").value(0))
                .andExpect(jsonPath("$.rejectedRows").value(1));

        assertThat(readingCount(machineId)).isZero();
    }

    @Test
    @DisplayName("a UTF-8 BOM does not break the first column")
    void bomIsTolerated() throws Exception {
        Tenant tenant = createTenant(Role.MAINTENANCE_MANAGER);
        UUID machineId = createMachine(tenant);

        // Excel writes a BOM. Without stripping it the first column name is
        // unrecognisable and the file fails for no reason the operator can see.
        String withBom = "\uFEFF" + "timestamp,sensor_code,value\n2026-03-14T13:00:00Z,RPM,1500\n";

        mvc.perform(
                        multipart("/api/v1/machines/" + machineId + "/readings/upload")
                                .file(csv(withBom))
                                .header("Authorization", "Bearer " + tokenFor(tenant.user())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acceptedRows").value(1));
    }

    // -------------------------------------------------------- authorisation

    @Test
    @DisplayName("a technician cannot upload readings")
    void technicianCannotUpload() throws Exception {
        Tenant admin = createTenant(Role.ADMIN);
        UUID machineId = createMachine(admin);

        User technician =
                new User(
                        admin.organization(),
                        "tech-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test",
                        passwordEncoder.encode(PASSWORD),
                        "Technician",
                        Role.TECHNICIAN);
        technician.setStatus(UserStatus.ACTIVE);
        users.save(technician);

        mvc.perform(
                        multipart("/api/v1/machines/" + machineId + "/readings/upload")
                                .file(csv(CSV))
                                .header("Authorization", "Bearer " + tokenFor(technician)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("readings cannot be pushed to another tenant's machine")
    void crossTenantIngestionReturnsNotFound() throws Exception {
        Tenant a = createTenant(Role.ADMIN);
        Tenant b = createTenant(Role.ADMIN);
        UUID machineId = createMachine(b);

        mvc.perform(
                        multipart("/api/v1/machines/" + machineId + "/readings/upload")
                                .file(csv(CSV))
                                .header("Authorization", "Bearer " + tokenFor(a.user())))
                .andExpect(status().isNotFound());

        assertThat(readingCount(machineId)).isZero();
    }

    // ---------------------------------------------------------------- reads

    @Test
    @DisplayName("the latest value per sensor is returned for the dashboard tiles")
    void latestPerSensor() throws Exception {
        Tenant tenant = createTenant(Role.MAINTENANCE_MANAGER);
        UUID machineId = createMachine(tenant);
        String token = tokenFor(tenant.user());

        mvc.perform(
                        multipart("/api/v1/machines/" + machineId + "/readings/upload")
                                .file(csv(CSV))
                                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        // The endpoint reads through machine_sensors, so the sensor has to be
        // configured on the machine for a tile to exist.
        jdbc.update(
                """
                INSERT INTO machine_sensors (machine_id, sensor_definition_id)
                SELECT ?, id FROM sensor_definitions WHERE code = 'TEMPERATURE'
                """,
                machineId);

        mvc.perform(
                        get("/api/v1/machines/" + machineId + "/latest")
                                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].sensorCode").value("TEMPERATURE"))
                // The most recent of the two temperature readings, not the first.
                .andExpect(jsonPath("$[0].value").value(62.6))
                // The unit comes from the seeded sensor definition, so this also
                // asserts that a non-ASCII unit survives the round trip through
                // the database and JSON encoding intact.
                .andExpect(jsonPath("$[0].unit").value("\u00B0C"));
    }

    @Test
    @DisplayName("a trend returns points oldest first")
    void trendIsOrdered() throws Exception {
        Tenant tenant = createTenant(Role.MAINTENANCE_MANAGER);
        UUID machineId = createMachine(tenant);
        String token = tokenFor(tenant.user());

        mvc.perform(
                        multipart("/api/v1/machines/" + machineId + "/readings/upload")
                                .file(csv(CSV))
                                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        mvc.perform(
                        get("/api/v1/machines/" + machineId + "/trend")
                                .param("sensorCode", "temperature")
                                .param("from", "2026-03-14T09:00:00Z")
                                .param("to", "2026-03-14T11:00:00Z")
                                .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].value").value(62.4))
                .andExpect(jsonPath("$[1].value").value(62.6));
    }

    @Test
    @DisplayName("a technician may read sensor data")
    void technicianMayRead() throws Exception {
        Tenant admin = createTenant(Role.ADMIN);
        UUID machineId = createMachine(admin);

        User technician =
                new User(
                        admin.organization(),
                        "tech2-" + UUID.randomUUID().toString().substring(0, 8) + "@example.test",
                        passwordEncoder.encode(PASSWORD),
                        "Technician",
                        Role.TECHNICIAN);
        technician.setStatus(UserStatus.ACTIVE);
        users.save(technician);

        // Reading is the technician's whole job; only writing is restricted.
        mvc.perform(
                        get("/api/v1/machines/" + machineId + "/latest")
                                .header("Authorization", "Bearer " + tokenFor(technician)))
                .andExpect(status().isOk());
    }
}
