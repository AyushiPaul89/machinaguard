-- V2: Machines and per-machine sensor configuration.
--
-- machine_types and sensor_definitions form a catalog. A NULL organization_id
-- on machine_types marks a global entry shared by all tenants; a non-NULL value
-- lets a tenant add its own type without affecting others.

-- -------------------------------------------------------------- machine_types
CREATE TABLE machine_types (
    id               UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  UUID         REFERENCES organizations (id) ON DELETE CASCADE,
    code             VARCHAR(40)  NOT NULL,
    name             VARCHAR(120) NOT NULL,
    description      TEXT,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- Two partial unique indexes: NULLs do not compare equal in a composite UNIQUE,
-- so a plain UNIQUE (organization_id, code) would allow duplicate global codes.
CREATE UNIQUE INDEX uq_machine_types_global_code
    ON machine_types (code) WHERE organization_id IS NULL;
CREATE UNIQUE INDEX uq_machine_types_org_code
    ON machine_types (organization_id, code) WHERE organization_id IS NOT NULL;

-- --------------------------------------------------------- sensor_definitions
CREATE TABLE sensor_definitions (
    id            UUID             PRIMARY KEY DEFAULT gen_random_uuid(),
    code          VARCHAR(40)      NOT NULL,
    display_name  VARCHAR(80)      NOT NULL,
    unit          VARCHAR(20)      NOT NULL,
    value_type    VARCHAR(20)      NOT NULL DEFAULT 'CONTINUOUS',
    typical_min   DOUBLE PRECISION,
    typical_max   DOUBLE PRECISION,
    created_at    TIMESTAMPTZ      NOT NULL DEFAULT now(),
    CONSTRAINT uq_sensor_definitions_code UNIQUE (code),
    CONSTRAINT ck_sensor_definitions_value_type
        CHECK (value_type IN ('CONTINUOUS', 'COUNTER', 'BOOLEAN')),
    CONSTRAINT ck_sensor_definitions_range
        CHECK (typical_min IS NULL OR typical_max IS NULL OR typical_min < typical_max)
);

-- -------------------------------------------------------------------- machines
CREATE TABLE machines (
    id                   UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id      UUID          NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    factory_id           UUID          NOT NULL REFERENCES factories (id) ON DELETE RESTRICT,
    machine_type_id      UUID          NOT NULL REFERENCES machine_types (id) ON DELETE RESTRICT,
    asset_code           VARCHAR(40)   NOT NULL,
    name                 VARCHAR(120)  NOT NULL,
    manufacturer         VARCHAR(80),
    model                VARCHAR(80),
    serial_number        VARCHAR(80),
    installed_at         DATE,
    criticality          VARCHAR(20)   NOT NULL DEFAULT 'MEDIUM',
    status               VARCHAR(20)   NOT NULL DEFAULT 'RUNNING',
    hourly_output_value  NUMERIC(12,2),
    location_note        VARCHAR(120),
    created_at           TIMESTAMPTZ   NOT NULL DEFAULT now(),
    updated_at           TIMESTAMPTZ,
    CONSTRAINT uq_machines_org_asset_code UNIQUE (organization_id, asset_code),
    CONSTRAINT ck_machines_criticality
        CHECK (criticality IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    CONSTRAINT ck_machines_status
        CHECK (status IN ('RUNNING', 'IDLE', 'DOWN', 'UNDER_MAINTENANCE', 'DECOMMISSIONED')),
    CONSTRAINT ck_machines_output_value
        CHECK (hourly_output_value IS NULL OR hourly_output_value >= 0)
);

CREATE INDEX ix_machines_factory_status ON machines (factory_id, status);
CREATE INDEX ix_machines_org ON machines (organization_id);

COMMENT ON COLUMN machines.criticality IS
    'Business importance to output. Owned by the Plant Manager. Shifts the health BAND, never the score.';
COMMENT ON COLUMN machines.hourly_output_value IS
    'Currency per hour of production. Powers estimated downtime cost.';

-- ------------------------------------------------------------- machine_sensors
-- Which sensors a given machine actually has, plus its alarm thresholds and the
-- learned healthy baseline. This is the table that makes "not every machine has
-- every sensor" a data concern instead of a schema concern.
CREATE TABLE machine_sensors (
    id                    UUID             PRIMARY KEY DEFAULT gen_random_uuid(),
    machine_id            UUID             NOT NULL REFERENCES machines (id) ON DELETE CASCADE,
    sensor_definition_id  UUID             NOT NULL REFERENCES sensor_definitions (id) ON DELETE RESTRICT,
    enabled               BOOLEAN          NOT NULL DEFAULT TRUE,
    warn_low              DOUBLE PRECISION,
    warn_high             DOUBLE PRECISION,
    alarm_low             DOUBLE PRECISION,
    alarm_high            DOUBLE PRECISION,
    baseline_mean         DOUBLE PRECISION,
    baseline_std          DOUBLE PRECISION,
    baseline_computed_at  TIMESTAMPTZ,
    created_at            TIMESTAMPTZ      NOT NULL DEFAULT now(),
    updated_at            TIMESTAMPTZ,
    CONSTRAINT uq_machine_sensors UNIQUE (machine_id, sensor_definition_id),
    -- Thresholds must nest correctly: alarm_low < warn_low < warn_high < alarm_high
    CONSTRAINT ck_machine_sensors_warn_order
        CHECK (warn_low IS NULL OR warn_high IS NULL OR warn_low < warn_high),
    CONSTRAINT ck_machine_sensors_alarm_order
        CHECK (alarm_low IS NULL OR alarm_high IS NULL OR alarm_low < alarm_high),
    CONSTRAINT ck_machine_sensors_low_nesting
        CHECK (alarm_low IS NULL OR warn_low IS NULL OR alarm_low <= warn_low),
    CONSTRAINT ck_machine_sensors_high_nesting
        CHECK (alarm_high IS NULL OR warn_high IS NULL OR warn_high <= alarm_high),
    CONSTRAINT ck_machine_sensors_baseline_std
        CHECK (baseline_std IS NULL OR baseline_std >= 0)
);

CREATE INDEX ix_machine_sensors_machine ON machine_sensors (machine_id) WHERE enabled;

COMMENT ON COLUMN machine_sensors.baseline_mean IS
    'This machine''s own healthy normal, learned from its first N days of normal data.';
