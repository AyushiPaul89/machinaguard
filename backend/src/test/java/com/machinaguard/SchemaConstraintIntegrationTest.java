package com.machinaguard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.machinaguard.support.IntegrationTest;

/**
 * Verifies that the migrations apply cleanly and that the schema's business
 * rules are actually enforced by the database.
 *
 * <p>These assert the constraints the application depends on being true. A
 * CHECK constraint that was written but silently not created would otherwise
 * only be discovered when bad data reached production.
 */
class SchemaConstraintIntegrationTest extends IntegrationTest {

    @Autowired private JdbcTemplate jdbc;

    private UUID organizationId() {
        UUID id = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO organizations (id, name, slug) VALUES (?, ?, ?)",
                id, "Test Manufacturing", "test-" + id.toString().substring(0, 8));
        return id;
    }

    private UUID machineId(UUID orgId) {
        UUID factoryId = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO factories (id, organization_id, code, name) VALUES (?, ?, ?, ?)",
                factoryId, orgId, "PLANT-A", "Plant A");
        UUID typeId = jdbc.queryForObject(
                "SELECT id FROM machine_types WHERE code = 'CNC_MILL'", UUID.class);
        UUID id = UUID.randomUUID();
        jdbc.update(
                """
                INSERT INTO machines (id, organization_id, factory_id, machine_type_id,
                                      asset_code, name, criticality)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                id, orgId, factoryId, typeId, "CNC-" + id.toString().substring(0, 4),
                "Test machine", "HIGH");
        return id;
    }

    @Test
    @DisplayName("all migrations applied successfully")
    void migrationsApplied() {
        Integer failed = jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE success = false", Integer.class);
        assertThat(failed).isZero();

        Integer applied = jdbc.queryForObject(
                "SELECT count(*) FROM flyway_schema_history WHERE success = true", Integer.class);
        assertThat(applied).isGreaterThanOrEqualTo(7);
    }

    @Test
    @DisplayName("reference data is seeded and idempotent")
    void referenceDataSeeded() {
        Integer sensors = jdbc.queryForObject(
                "SELECT count(*) FROM sensor_definitions", Integer.class);
        assertThat(sensors).isGreaterThanOrEqualTo(7);

        Integer types = jdbc.queryForObject(
                "SELECT count(*) FROM machine_types WHERE organization_id IS NULL", Integer.class);
        assertThat(types).isGreaterThanOrEqualTo(7);
    }

    // ------------------------------------------------------------- machine_health

    @Test
    @DisplayName("a machine with no data cannot report a health score")
    void healthScoreRequiresData() {
        UUID orgId = organizationId();
        UUID machine = machineId(orgId);

        // Reporting a score while claiming no data is available is the failure
        // mode that would show a dead machine as healthy. It must be impossible.
        assertThatThrownBy(() -> jdbc.update(
                        """
                        INSERT INTO machine_health (organization_id, machine_id, score, band,
                                                    unavailable_reason, computed_at)
                        VALUES (?, ?, 95, 'HEALTHY', 'NO_DATA', now())
                        """,
                        orgId, machine))
                .hasMessageContaining("ck_machine_health_null_consistency");
    }

    @Test
    @DisplayName("unavailable health must state a reason")
    void unavailableHealthRequiresReason() {
        UUID orgId = organizationId();
        UUID machine = machineId(orgId);

        assertThatThrownBy(() -> jdbc.update(
                        """
                        INSERT INTO machine_health (organization_id, machine_id, score, band,
                                                    computed_at)
                        VALUES (?, ?, NULL, NULL, now())
                        """,
                        orgId, machine))
                .hasMessageContaining("ck_machine_health_null_consistency");
    }

    // -------------------------------------------------------------------- alerts

    @Test
    @DisplayName("only one live alert may exist per machine and condition")
    void liveAlertsAreDeduplicated() {
        UUID orgId = organizationId();
        UUID machine = machineId(orgId);
        String dedupeKey = "ANOMALY:" + machine + ":VIBRATION_RMS";

        jdbc.update(
                """
                INSERT INTO alerts (organization_id, machine_id, type, severity, title, dedupe_key)
                VALUES (?, ?, 'ANOMALY_DETECTED', 'WARNING', 'Vibration anomaly', ?)
                """,
                orgId, machine, dedupeKey);

        // A sustained condition must increment the existing alert, not insert a
        // second one. Without this a single fault produces hundreds of alerts.
        assertThatThrownBy(() -> jdbc.update(
                        """
                        INSERT INTO alerts (organization_id, machine_id, type, severity, title, dedupe_key)
                        VALUES (?, ?, 'ANOMALY_DETECTED', 'WARNING', 'Vibration anomaly', ?)
                        """,
                        orgId, machine, dedupeKey))
                .hasMessageContaining("uq_alerts_live_dedupe");
    }

    @Test
    @DisplayName("a condition may recur after the previous alert is resolved")
    void resolvedAlertsDoNotBlockRecurrence() {
        UUID orgId = organizationId();
        UUID machine = machineId(orgId);
        String dedupeKey = "ANOMALY:" + machine + ":TEMPERATURE";

        jdbc.update(
                """
                INSERT INTO alerts (organization_id, machine_id, type, severity, title,
                                    dedupe_key, status, resolved_at)
                VALUES (?, ?, 'ANOMALY_DETECTED', 'WARNING', 'Overheating', ?, 'RESOLVED', now())
                """,
                orgId, machine, dedupeKey);

        int inserted = jdbc.update(
                """
                INSERT INTO alerts (organization_id, machine_id, type, severity, title, dedupe_key)
                VALUES (?, ?, 'ANOMALY_DETECTED', 'WARNING', 'Overheating again', ?)
                """,
                orgId, machine, dedupeKey);

        assertThat(inserted).isOne();
    }

    // ----------------------------------------------------------- sensor_readings

    @Test
    @DisplayName("duplicate readings for the same instant are rejected")
    void readingsAreIdempotent() {
        UUID orgId = organizationId();
        UUID machine = machineId(orgId);

        jdbc.update(
                """
                INSERT INTO sensor_readings (machine_id, sensor_code, recorded_at, value)
                VALUES (?, 'TEMPERATURE', '2026-01-06T10:00:00Z', 62.4)
                """,
                machine);

        // Re-uploading the same CSV must not double-count. The unique constraint
        // is what makes ingestion safely retryable.
        assertThatThrownBy(() -> jdbc.update(
                        """
                        INSERT INTO sensor_readings (machine_id, sensor_code, recorded_at, value)
                        VALUES (?, 'TEMPERATURE', '2026-01-06T10:00:00Z', 62.4)
                        """,
                        machine))
                .hasMessageContaining("uq_sensor_readings_point");
    }

    // ----------------------------------------------------------- machine_sensors

    @Test
    @DisplayName("sensor thresholds must nest correctly")
    void thresholdsMustNest() {
        UUID orgId = organizationId();
        UUID machine = machineId(orgId);
        UUID sensorDef = jdbc.queryForObject(
                "SELECT id FROM sensor_definitions WHERE code = 'VIBRATION_RMS'", UUID.class);

        // warn_high above alarm_high is nonsense and would make the alerting
        // rules unreadable. Reject it at the boundary rather than defending
        // against it in every consumer.
        assertThatThrownBy(() -> jdbc.update(
                        """
                        INSERT INTO machine_sensors (machine_id, sensor_definition_id, sensor_code,
                                                     warn_high, alarm_high)
                        VALUES (?, ?, 'VIBRATION_RMS', 9.0, 4.0)
                        """,
                        machine, sensorDef))
                .hasMessageContaining("ck_machine_sensors_threshold_order");
    }

    // ----------------------------------------------------- cross-tenant hygiene

    @Test
    @DisplayName("asset codes are unique per organization, not globally")
    void assetCodesAreScopedToOrganization() {
        UUID orgA = organizationId();
        UUID orgB = organizationId();

        UUID machineA = machineId(orgA);
        String code = jdbc.queryForObject(
                "SELECT asset_code FROM machines WHERE id = ?", String.class, machineA);

        UUID factoryB = UUID.randomUUID();
        jdbc.update(
                "INSERT INTO factories (id, organization_id, code, name) VALUES (?, ?, ?, ?)",
                factoryB, orgB, "PLANT-A", "Plant A");
        UUID typeId = jdbc.queryForObject(
                "SELECT id FROM machine_types WHERE code = 'CNC_MILL'", UUID.class);

        // Two customers may both call a machine CNC-001. Global uniqueness would
        // leak the existence of other tenants' assets through conflict errors.
        int inserted = jdbc.update(
                """
                INSERT INTO machines (id, organization_id, factory_id, machine_type_id,
                                      asset_code, name, criticality)
                VALUES (?, ?, ?, ?, ?, ?, 'HIGH')
                """,
                UUID.randomUUID(), orgB, factoryB, typeId, code, "Same code, other tenant");

        assertThat(inserted).isOne();
    }
}
