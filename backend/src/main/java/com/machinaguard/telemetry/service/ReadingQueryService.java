package com.machinaguard.telemetry.service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.machinaguard.assets.repo.MachineRepository;
import com.machinaguard.common.error.NotFoundException;
import com.machinaguard.telemetry.api.dto.LatestReadingResponse;
import com.machinaguard.telemetry.api.dto.ReadingPointResponse;

/**
 * Read paths for sensor data.
 *
 * <p>Plain SQL rather than JPA. These two queries are the hottest in the
 * application -- every dashboard load runs them -- and both depend on a
 * specific access plan that an entity query gives no control over.
 */
@Service
@Transactional(readOnly = true)
public class ReadingQueryService {

    /**
     * Latest value per sensor.
     *
     * <p>Written as a lateral join rather than the obvious {@code DISTINCT ON}.
     * The benchmark in scripts/benchmark/index_benchmark.sql measured the
     * {@code DISTINCT ON} form at 95.77 ms for a single machine with 50,000
     * readings: it cannot use the index's descending order to stop early, so it
     * sorts every row the machine has ever produced in order to return five.
     * Ten machines on one dashboard would have cost about a second against a
     * 300 ms budget.
     *
     * <p>The lateral form asks for one row per sensor and lets the index on
     * {@code (machine_id, sensor_code, recorded_at DESC)} satisfy each with a
     * backwards scan that stops at the first match. The cost stops growing with
     * history, which is the property that matters: the {@code DISTINCT ON}
     * version gets slower every day the machine runs.
     */
    private static final String LATEST_PER_SENSOR =
            """
            SELECT d.code,
                   d.display_name,
                   d.unit,
                   latest.value,
                   latest.recorded_at
              FROM machine_sensors ms
              JOIN sensor_definitions d ON d.id = ms.sensor_definition_id
              CROSS JOIN LATERAL (
                   SELECT r.value, r.recorded_at
                     FROM sensor_readings r
                    WHERE r.machine_id = ms.machine_id
                      AND r.sensor_code = d.code
                    ORDER BY r.recorded_at DESC
                    LIMIT 1
              ) AS latest
             WHERE ms.machine_id = ?
               AND ms.enabled
             ORDER BY d.code
            """;

    private static final String TREND =
            """
            SELECT recorded_at, value
              FROM sensor_readings
             WHERE machine_id = ?
               AND sensor_code = ?
               AND recorded_at >= ?
               AND recorded_at < ?
             ORDER BY recorded_at
             LIMIT ?
            """;

    /** More points than a chart can render; beyond this the data needs downsampling. */
    private static final int MAX_POINTS = 5_000;

    private final JdbcTemplate jdbc;
    private final MachineRepository machines;

    public ReadingQueryService(JdbcTemplate jdbc, MachineRepository machines) {
        this.jdbc = jdbc;
        this.machines = machines;
    }

    public List<LatestReadingResponse> latestPerSensor(UUID organizationId, UUID machineId) {
        requireMachine(organizationId, machineId);
        return jdbc.query(
                LATEST_PER_SENSOR,
                (rs, row) ->
                        new LatestReadingResponse(
                                rs.getString("code"),
                                rs.getString("display_name"),
                                rs.getString("unit"),
                                (Double) rs.getObject("value"),
                                rs.getTimestamp("recorded_at").toInstant()),
                machineId);
    }

    public List<ReadingPointResponse> trend(
            UUID organizationId, UUID machineId, String sensorCode, Instant from, Instant to) {
        requireMachine(organizationId, machineId);
        return jdbc.query(
                TREND,
                (rs, row) ->
                        new ReadingPointResponse(
                                rs.getTimestamp("recorded_at").toInstant(),
                                (Double) rs.getObject("value")),
                machineId,
                sensorCode.trim().toUpperCase(java.util.Locale.ROOT),
                java.sql.Timestamp.from(from),
                java.sql.Timestamp.from(to),
                MAX_POINTS);
    }

    /**
     * Tenant check before any raw SQL runs.
     *
     * <p>The queries below take a machine id straight from the URL. Without
     * this the scoping would depend on remembering to add an organization
     * predicate to each one, and the first query written without it would read
     * another tenant's readings without anything failing.
     */
    private void requireMachine(UUID organizationId, UUID machineId) {
        if (machines.findScoped(machineId, organizationId).isEmpty()) {
            throw new NotFoundException("Machine", machineId);
        }
    }
}
