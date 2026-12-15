-- V5: Alerts and the maintenance workflow. This is where the loop closes.

-- ---------------------------------------------------------------------- alerts
CREATE TABLE alerts (
    id                   UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id      UUID         NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    machine_id           UUID         NOT NULL REFERENCES machines (id) ON DELETE CASCADE,
    type                 VARCHAR(30)  NOT NULL,
    severity             VARCHAR(20)  NOT NULL,
    title                VARCHAR(200) NOT NULL,
    description          TEXT,
    status               VARCHAR(20)  NOT NULL DEFAULT 'OPEN',
    dedupe_key           VARCHAR(200) NOT NULL,
    occurrence_count     INTEGER      NOT NULL DEFAULT 1,
    first_triggered_at   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    last_triggered_at    TIMESTAMPTZ  NOT NULL DEFAULT now(),
    source_inference_id  UUID         REFERENCES model_inferences (id) ON DELETE SET NULL,
    payload              JSONB,
    acknowledged_by      UUID         REFERENCES users (id) ON DELETE SET NULL,
    acknowledged_at      TIMESTAMPTZ,
    resolved_by          UUID         REFERENCES users (id) ON DELETE SET NULL,
    resolved_at          TIMESTAMPTZ,
    auto_resolved        BOOLEAN      NOT NULL DEFAULT FALSE,
    CONSTRAINT ck_alerts_type CHECK (type IN (
        'THRESHOLD_BREACH', 'ANOMALY_DETECTED', 'HIGH_FAILURE_RISK',
        'HEALTH_DEGRADATION', 'DATA_STALE')),
    CONSTRAINT ck_alerts_severity CHECK (severity IN ('INFO', 'WARNING', 'CRITICAL')),
    CONSTRAINT ck_alerts_status CHECK (status IN ('OPEN', 'ACKNOWLEDGED', 'RESOLVED', 'DISMISSED')),
    CONSTRAINT ck_alerts_occurrence CHECK (occurrence_count >= 1),
    CONSTRAINT ck_alerts_trigger_order CHECK (first_triggered_at <= last_triggered_at)
);

-- Deduplication. Only ONE live alert per (machine, condition) may exist; a
-- recurrence increments occurrence_count instead of inserting. Without this a
-- sustained condition produces 288 identical alerts per machine per day.
CREATE UNIQUE INDEX uq_alerts_live_dedupe
    ON alerts (machine_id, dedupe_key)
    WHERE status IN ('OPEN', 'ACKNOWLEDGED');

CREATE INDEX ix_alerts_triage
    ON alerts (organization_id, status, severity, last_triggered_at DESC);
CREATE INDEX ix_alerts_machine ON alerts (machine_id, first_triggered_at DESC);

COMMENT ON COLUMN alerts.dedupe_key IS
    'Stable identity of the condition, e.g. ANOMALY:{machine_id}:VIBRATION_RMS.';
COMMENT ON CONSTRAINT ck_alerts_type ON alerts IS
    'DATA_STALE matters most: a machine that stopped reporting is a bigger problem than one reporting high vibration.';

-- ----------------------------------------------------------- maintenance_tasks
CREATE TABLE maintenance_tasks (
    id               UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    organization_id  UUID         NOT NULL REFERENCES organizations (id) ON DELETE CASCADE,
    machine_id       UUID         NOT NULL REFERENCES machines (id) ON DELETE RESTRICT,
    alert_id         UUID         REFERENCES alerts (id) ON DELETE SET NULL,
    task_number      VARCHAR(20)  NOT NULL,
    title            VARCHAR(200) NOT NULL,
    description      TEXT,
    type             VARCHAR(20)  NOT NULL,
    priority         VARCHAR(20)  NOT NULL DEFAULT 'MEDIUM',
    status           VARCHAR(20)  NOT NULL DEFAULT 'OPEN',
    assigned_to      UUID         REFERENCES users (id) ON DELETE SET NULL,
    created_by       UUID         REFERENCES users (id) ON DELETE SET NULL,
    due_at           TIMESTAMPTZ,
    created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
    started_at       TIMESTAMPTZ,
    completed_at     TIMESTAMPTZ,
    cancelled_at     TIMESTAMPTZ,
    version          BIGINT       NOT NULL DEFAULT 0,
    CONSTRAINT uq_maintenance_tasks_number UNIQUE (organization_id, task_number),
    CONSTRAINT ck_maintenance_tasks_type CHECK (type IN (
        'PREVENTIVE', 'PREDICTIVE', 'CORRECTIVE', 'INSPECTION')),
    CONSTRAINT ck_maintenance_tasks_priority CHECK (priority IN (
        'LOW', 'MEDIUM', 'HIGH', 'URGENT')),
    CONSTRAINT ck_maintenance_tasks_status CHECK (status IN (
        'OPEN', 'ASSIGNED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED')),
    -- An assigned-or-beyond task must have an assignee.
    CONSTRAINT ck_maintenance_tasks_assignee
        CHECK (status NOT IN ('ASSIGNED', 'IN_PROGRESS') OR assigned_to IS NOT NULL),
    CONSTRAINT ck_maintenance_tasks_completed_at
        CHECK ((status = 'COMPLETED') = (completed_at IS NOT NULL)),
    CONSTRAINT ck_maintenance_tasks_time_order
        CHECK (started_at IS NULL OR completed_at IS NULL OR started_at <= completed_at)
);

CREATE INDEX ix_maintenance_tasks_assignee ON maintenance_tasks (assigned_to, status);
CREATE INDEX ix_maintenance_tasks_machine ON maintenance_tasks (machine_id, created_at DESC);
CREATE INDEX ix_maintenance_tasks_board ON maintenance_tasks (organization_id, status, priority);

COMMENT ON COLUMN maintenance_tasks.alert_id IS
    'Provenance from prediction to action. Preserved for the lifetime of the task.';
COMMENT ON COLUMN maintenance_tasks.version IS
    'Optimistic locking. Two people editing one task must not silently overwrite each other.';

-- Per-organization work order numbering, e.g. WO-2026-0142.
CREATE SEQUENCE maintenance_task_number_seq START 1;

-- --------------------------------------------------------- maintenance_records
-- Exactly one per completed task. The outcome, and the feedback signal.
CREATE TABLE maintenance_records (
    id                  UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    task_id             UUID          NOT NULL REFERENCES maintenance_tasks (id) ON DELETE CASCADE,
    machine_id          UUID          NOT NULL REFERENCES machines (id) ON DELETE RESTRICT,
    performed_by        UUID          REFERENCES users (id) ON DELETE SET NULL,
    findings            TEXT          NOT NULL,
    action_taken        TEXT          NOT NULL,
    root_cause          VARCHAR(60),
    parts_replaced      JSONB,
    labour_hours        NUMERIC(6,2),
    parts_cost          NUMERIC(12,2),
    downtime_minutes    INTEGER,
    outcome             VARCHAR(30)   NOT NULL,
    prediction_verdict  VARCHAR(20),
    notes               TEXT,
    completed_at        TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT uq_maintenance_records_task UNIQUE (task_id),
    CONSTRAINT ck_maintenance_records_root_cause CHECK (root_cause IS NULL OR root_cause IN (
        'BEARING_WEAR', 'MISALIGNMENT', 'LUBRICATION', 'ELECTRICAL',
        'TOOL_WEAR', 'COOLANT', 'SENSOR_FAULT', 'NONE_FOUND', 'OTHER')),
    CONSTRAINT ck_maintenance_records_outcome CHECK (outcome IN (
        'RESOLVED', 'PARTIALLY_RESOLVED', 'NOT_REPRODUCED', 'DEFERRED')),
    CONSTRAINT ck_maintenance_records_verdict CHECK (prediction_verdict IS NULL OR prediction_verdict IN (
        'TRUE_POSITIVE', 'FALSE_POSITIVE', 'UNCLEAR')),
    CONSTRAINT ck_maintenance_records_non_negative
        CHECK (COALESCE(labour_hours, 0) >= 0
           AND COALESCE(parts_cost, 0) >= 0
           AND COALESCE(downtime_minutes, 0) >= 0)
);

CREATE INDEX ix_maintenance_records_machine ON maintenance_records (machine_id, completed_at DESC);
CREATE INDEX ix_maintenance_records_verdict
    ON maintenance_records (prediction_verdict) WHERE prediction_verdict IS NOT NULL;

COMMENT ON COLUMN maintenance_records.prediction_verdict IS
    'The technician answering "was the system right?". Source of the live model precision figure. '
    'Nullable because a task unlinked from any alert has no prediction to judge.';
