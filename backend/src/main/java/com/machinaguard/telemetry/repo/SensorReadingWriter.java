package com.machinaguard.telemetry.repo;

import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.machinaguard.telemetry.service.ReadingRow;

/**
 * Bulk reading insert.
 *
 * <p>Plain JDBC rather than JPA, for two reasons that both matter here.
 *
 * <p>First, idempotency. {@code ON CONFLICT DO NOTHING} against
 * {@code uq_sensor_readings} makes re-uploading the same CSV a no-op instead of
 * a duplicate-key failure or, worse, double-counted readings. Operators re-send
 * files constantly -- a gateway retries, someone is unsure whether yesterday's
 * upload worked -- and ingestion that is not safely repeatable corrupts the
 * data it is meant to collect. JPA has no portable upsert, so expressing this
 * through the entity manager would mean reading every row first to check.
 *
 * <p>Second, volume. A week of five sensors at five-second intervals is about
 * 600,000 rows. Persisting those as managed entities would hold every one in
 * the persistence context; a batched prepared statement does not.
 */
@Repository
public class SensorReadingWriter {

    /** Matches hibernate.jdbc.batch_size so the driver sends one round trip per chunk. */
    private static final int BATCH_SIZE = 1000;

    private static final String INSERT =
            """
            INSERT INTO sensor_readings (machine_id, sensor_code, recorded_at, value, quality, batch_id)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT ON CONSTRAINT uq_sensor_readings DO NOTHING
            """;

    private final JdbcTemplate jdbc;

    public SensorReadingWriter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Inserts the rows, skipping any that already exist.
     *
     * @return how many rows were genuinely new
     */
    public int insertIgnoringDuplicates(UUID machineId, UUID batchId, List<ReadingRow> rows) {
        int inserted = 0;
        for (int start = 0; start < rows.size(); start += BATCH_SIZE) {
            List<ReadingRow> chunk = rows.subList(start, Math.min(start + BATCH_SIZE, rows.size()));
            // This overload returns one int[] per batch, hence int[][].
            int[][] results =
                    jdbc.batchUpdate(
                            INSERT,
                            chunk,
                            chunk.size(),
                            (PreparedStatement statement, ReadingRow row) -> {
                                statement.setObject(1, machineId);
                                statement.setString(2, row.sensorCode());
                                statement.setTimestamp(3, Timestamp.from(row.recordedAt()));
                                statement.setDouble(4, row.value());
                                statement.setInt(5, row.quality());
                                if (batchId == null) {
                                    statement.setNull(6, Types.OTHER);
                                } else {
                                    statement.setObject(6, batchId);
                                }
                            });
            for (int[] batch : results) {
                for (int result : batch) {
                    // A conflicting row reports 0 rather than failing, which is
                    // exactly what makes the count meaningful: it is new rows,
                    // not rows submitted.
                    if (result > 0) {
                        inserted += result;
                    }
                }
            }
        }
        return inserted;
    }
}
