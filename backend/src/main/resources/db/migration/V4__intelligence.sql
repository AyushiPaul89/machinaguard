-- V4: Model registry, inference results and health score history.

-- -------------------------------------------------------------- model_versions
-- Immutable once created. A retrain produces a new row, never an update.
-- This table is the MLOps story: every prediction traces to a known artifact
-- with recorded metrics.
CREATE TABLE model_versions (
    id               UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    task             VARCHAR(30) NOT NULL,
    algorithm        VARCHAR(40) NOT NULL,
    version          VARCHAR(30) NOT NULL,
    scope            VARCHAR(20) NOT NULL DEFAULT 'MACHINE_TYPE',
    scope_ref        UUID,
    feature_version  VARCHAR(20) NOT NULL,
    trained_at       TIMESTAMPTZ NOT NULL,
    training_rows    INTEGER,
    hyperparameters  JSONB,
    metrics          JSONB,
    artifact_ref     VARCHAR(255),
    is_active        BOOLEAN     NOT NULL DEFAULT FALSE,
    notes            TEXT,
    created_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_model_versions UNIQUE (task, version),
    CONSTRAINT ck_model_versions_task
        CHECK (task IN ('ANOMALY', 'FAILURE_RISK')),
    CONSTRAINT ck_model_versions_scope
        CHECK (scope IN ('GLOBAL', 'MACHINE_TYPE', 'MACHINE')),
    CONSTRAINT ck_model_versions_scope_ref
        CHECK ((scope = 'GLOBAL' AND scope_ref IS NULL) OR (scope <> 'GLOBAL' AND scope_ref IS NOT NULL))
);

-- At most one active model per (task, scope, scope_ref).
CREATE UNIQUE INDEX uq_model_versions_active_scoped
    ON model_versions (task, scope, scope_ref) WHERE is_active AND scope_ref IS NOT NULL;
CREATE UNIQUE INDEX uq_model_versions_active_global
    ON model_versions (task, scope) WHERE is_active AND scope_ref IS NULL;

COMMENT ON COLUMN model_versions.metrics IS
    'Lead with PR-AUC. Accuracy is meaningless on rare-event data and is deliberately not the headline.';
COMMENT ON COLUMN model_versions.artifact_ref IS
    'Filename in ml-service/artifacts. The binary itself is never committed to git.';

-- ------------------------------------------------------------ model_inferences
CREATE TABLE model_inferences (
    id                 UUID             PRIMARY KEY DEFAULT gen_random_uuid(),
    machine_id         UUID             NOT NULL REFERENCES machines (id) ON DELETE CASCADE,
    feature_window_id  UUID             NOT NULL REFERENCES feature_windows (id) ON DELETE CASCADE,
    model_version_id   UUID             NOT NULL REFERENCES model_versions (id) ON DELETE RESTRICT,
    anomaly_score      DOUBLE PRECISION,
    is_anomaly         BOOLEAN,
    failure_risk       DOUBLE PRECISION,
    contributions      JSONB,
    latency_ms         INTEGER,
    created_at         TIMESTAMPTZ      NOT NULL DEFAULT now(),
    CONSTRAINT uq_model_inferences UNIQUE (feature_window_id, model_version_id),
    CONSTRAINT ck_model_inferences_anomaly_score
        CHECK (anomaly_score IS NULL OR anomaly_score BETWEEN 0 AND 1),
    CONSTRAINT ck_model_inferences_failure_risk
        CHECK (failure_risk IS NULL OR failure_risk BETWEEN 0 AND 1)
);

CREATE INDEX ix_model_inferences_machine_created
    ON model_inferences (machine_id, created_at DESC);

COMMENT ON COLUMN model_inferences.anomaly_score IS
    'Normalised 0-1 via a percentile transform fitted at training time, so scores are comparable across models.';
COMMENT ON COLUMN model_inferences.contributions IS
    'Explanation stored at inference time, not recomputed per page view.';
COMMENT ON CONSTRAINT uq_model_inferences ON model_inferences IS
    'Makes the scheduled scoring job idempotent.';

-- -------------------------------------------------------------- machine_health
-- Append-only time series, not one mutable row per machine. Costs almost
-- nothing and yields the health-over-time chart.
CREATE TABLE machine_health (
    id                     UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    machine_id             UUID          NOT NULL REFERENCES machines (id) ON DELETE CASCADE,
    computed_at            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    health_score           NUMERIC(5,2),
    band                   VARCHAR(20),
    anomaly_component      NUMERIC(5,2),
    risk_component         NUMERIC(5,2),
    trend_component        NUMERIC(5,2),
    threshold_component    NUMERIC(5,2),
    maintenance_component  NUMERIC(5,2),
    breakdown              JSONB,
    unavailable_reason     VARCHAR(60),
    source_inference_id    UUID          REFERENCES model_inferences (id) ON DELETE SET NULL,
    CONSTRAINT ck_machine_health_score
        CHECK (health_score IS NULL OR health_score BETWEEN 0 AND 100),
    CONSTRAINT ck_machine_health_band
        CHECK (band IS NULL OR band IN ('HEALTHY', 'GOOD', 'WARNING', 'CRITICAL')),
    -- A machine with no data must report NULL with a reason, never a score.
    -- Silently reporting a dead machine as healthy is the worst failure mode here.
    CONSTRAINT ck_machine_health_null_consistency
        CHECK ((health_score IS NOT NULL AND band IS NOT NULL AND unavailable_reason IS NULL)
            OR (health_score IS NULL AND band IS NULL AND unavailable_reason IS NOT NULL))
);

CREATE INDEX ix_machine_health_machine_computed
    ON machine_health (machine_id, computed_at DESC);

COMMENT ON TABLE machine_health IS
    'Score snapshots over time. The score is a deterministic weighted formula, not a model output.';
COMMENT ON COLUMN machine_health.breakdown IS
    'Full audit of the calculation. Powers the "why 63?" panel and feeds the AI assistant context pack.';
COMMENT ON COLUMN machine_health.unavailable_reason IS
    'e.g. NO_DATA, STALE_DATA, NO_BASELINE, ML_UNAVAILABLE.';
