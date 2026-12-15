-- V3: Sensor data. The highest-volume tables in the system.
--
-- See docs/adr/0003-long-format-sensor-storage.md for the reasoning.
-- Raw readings are long-format for extensibility; feature_windows is the
-- derived wide table that ML and the dashboard read. feature_windows is a
-- cache: it can always be rebuilt from sensor_readings.

-- ---------------------------------------------------------- ingestion_batches
CREATE TABLE ingestion_batches (
    id               UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  UUID         NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    machine_id       UUID         REFERENCES machines (id) ON DELETE SET NULL,
    source           VARCHAR(20)  NOT NULL,
    filename         VARCHAR(255),
    status           VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
    total_rows       INTEGER      NOT NULL DEFAULT 0,
    accepted_rows    INTEGER      NOT NULL DEFAULT 0,
    rejected_rows    INTEGER      NOT NULL DEFAULT 0,
    error_report     JSONB,
    uploaded_by      UUID         REFERENCES users (id) ON DELETE SET NULL,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    completed_at     TIMESTAMPTZ,
    CONSTRAINT ck_ingestion_batches_source
        CHECK (source IN ('CSV', 'API', 'SIMULATOR')),
    CONSTRAINT ck_ingestion_batches_status
        CHECK (status IN ('PENDING', 'PROCESSING', 'COMPLETED', 'FAILED')),
    CONSTRAINT ck_ingestion_batches_counts
        CHECK (total_rows >= 0 AND accepted_rows >= 0 AND rejected_rows >= 0
               AND accepted_rows + rejected_rows <= total_rows)
);

CREATE INDEX ix_ingestion_batches_org_created
    ON ingestion_batches (organization_id, created_at DESC);

COMMENT ON COLUMN ingestion_batches.machine_id IS
    'NULL when the upload spans multiple machines.';
COMMENT ON COLUMN ingestion_batches.error_report IS
    'Array of {row, column, reason}. Valid rows still commit; partial success is correct behaviour.';

-- ------------------------------------------------------------ sensor_readings
-- BIGSERIAL rather than UUID: high volume, never exposed individually, and a
-- compact sequential key keeps the index small.
CREATE TABLE sensor_readings (
    id           BIGSERIAL        PRIMARY KEY,
    machine_id   UUID             NOT NULL REFERENCES machines (id) ON DELETE CASCADE,
    sensor_code  VARCHAR(40)      NOT NULL,
    recorded_at  TIMESTAMPTZ      NOT NULL,
    value        DOUBLE PRECISION NOT NULL,
    quality      SMALLINT         NOT NULL DEFAULT 100,
    batch_id     UUID             REFERENCES ingestion_batches (id) ON DELETE SET NULL,
    CONSTRAINT uq_sensor_readings UNIQUE (machine_id, sensor_code, recorded_at),
    CONSTRAINT ck_sensor_readings_quality CHECK (quality BETWEEN 0 AND 100)
);

-- The index that matters. Column order is deliberate: equality predicates
-- (machine_id, sensor_code) first, range predicate (recorded_at) last, DESC
-- because every query wants the most recent data.
--
-- Phase 3 task: benchmark a 7-day range query with and without this index over
-- ~500k rows and record both numbers in ADR-0003.
CREATE INDEX ix_sensor_readings_lookup
    ON sensor_readings (machine_id, sensor_code, recorded_at DESC);

CREATE INDEX ix_sensor_readings_batch
    ON sensor_readings (batch_id) WHERE batch_id IS NOT NULL;

COMMENT ON TABLE sensor_readings IS
    'System of record for telemetry. Partition BY RANGE (recorded_at) monthly if this exceeds ~20M rows.';
COMMENT ON COLUMN sensor_readings.quality IS
    '100 = measured. Below 100 marks interpolated or suspect values.';
COMMENT ON CONSTRAINT uq_sensor_readings ON sensor_readings IS
    'Makes re-upload idempotent: ON CONFLICT DO NOTHING on ingestion.';

-- ------------------------------------------------------------ feature_windows
-- Derived, wide, ML-facing. Written by a scheduled job that pivots readings
-- into fixed buckets using SQL window functions.
CREATE TABLE feature_windows (
    id               UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    machine_id       UUID        NOT NULL REFERENCES machines (id) ON DELETE CASCADE,
    window_start     TIMESTAMPTZ NOT NULL,
    window_end       TIMESTAMPTZ NOT NULL,
    window_seconds   INTEGER     NOT NULL DEFAULT 300,
    reading_count    INTEGER     NOT NULL,
    features         JSONB       NOT NULL,
    feature_version  VARCHAR(20) NOT NULL,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_feature_windows UNIQUE (machine_id, window_start, window_seconds),
    CONSTRAINT ck_feature_windows_order CHECK (window_start < window_end),
    CONSTRAINT ck_feature_windows_counts CHECK (reading_count >= 0 AND window_seconds > 0)
);

CREATE INDEX ix_feature_windows_machine_start
    ON feature_windows (machine_id, window_start DESC);

COMMENT ON COLUMN feature_windows.features IS
    'JSONB so the feature set can change without a migration. Keys follow FEATURE_ORDER in the ML service.';
COMMENT ON COLUMN feature_windows.feature_version IS
    'Ties a row to the FEATURE_ORDER contract that produced it, so older rows stay interpretable.';
