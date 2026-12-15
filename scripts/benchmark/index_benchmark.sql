-- Benchmark for ADR-0003: does the composite index on sensor_readings
-- actually serve the query pattern the product depends on?
--
-- The claim under test: ix_sensor_readings_lookup (machine_id, sensor_code,
-- recorded_at DESC) turns the trend query from a sequential scan into an
-- index scan, and the column order matters.
--
-- Run with:  psql -f scripts/benchmark/index_benchmark.sql
-- Expects the migrations to have been applied already.

\timing on
\set ON_ERROR_STOP on

-- ---------------------------------------------------------------- fixtures
BEGIN;

INSERT INTO organizations (id, name, slug)
VALUES ('00000000-0000-0000-0000-0000000000b1', 'Benchmark Co', 'benchmark-co')
ON CONFLICT (slug) DO NOTHING;

INSERT INTO factories (id, organization_id, code, name)
VALUES ('00000000-0000-0000-0000-0000000000b2',
        '00000000-0000-0000-0000-0000000000b1', 'BENCH', 'Benchmark Plant')
ON CONFLICT DO NOTHING;

INSERT INTO machines (id, organization_id, factory_id, machine_type_id,
                      asset_code, name, criticality)
SELECT '00000000-0000-0000-0000-0000000000b3',
       '00000000-0000-0000-0000-0000000000b1',
       '00000000-0000-0000-0000-0000000000b2',
       mt.id, 'BENCH-001', 'Benchmark machine', 'HIGH'
FROM machine_types mt
WHERE mt.code = 'CNC_MILL' AND mt.organization_id IS NULL
ON CONFLICT DO NOTHING;

-- Nine more machines, so the index has to discriminate between them rather
-- than every row belonging to the machine being queried.
INSERT INTO machines (organization_id, factory_id, machine_type_id,
                      asset_code, name, criticality)
SELECT '00000000-0000-0000-0000-0000000000b1',
       '00000000-0000-0000-0000-0000000000b2',
       mt.id, 'BENCH-' || lpad(g::text, 3, '0'),
       'Benchmark machine ' || g, 'MEDIUM'
FROM generate_series(2, 10) g
CROSS JOIN machine_types mt
WHERE mt.code = 'CNC_MILL' AND mt.organization_id IS NULL
ON CONFLICT DO NOTHING;

COMMIT;

-- ------------------------------------------------------------------- data
-- 10 machines x 5 sensors x 10,000 points = 500,000 rows.
-- Roughly 35 days at one-minute resolution for a small plant, which is the
-- scale a pilot customer would actually reach.
INSERT INTO sensor_readings (machine_id, sensor_code, recorded_at, value)
SELECT m.id,
       s.code,
       timestamptz '2026-01-01 00:00:00+00' + (g || ' minutes')::interval,
       50 + 10 * sin(g / 90.0) + random()
FROM machines m
CROSS JOIN (VALUES ('TEMPERATURE'), ('VIBRATION_RMS'), ('SPINDLE_CURRENT'),
                   ('RPM'), ('PRESSURE')) AS s(code)
CROSS JOIN generate_series(0, 9999) g
WHERE m.asset_code LIKE 'BENCH-%'
ON CONFLICT (machine_id, sensor_code, recorded_at) DO NOTHING;

ANALYZE sensor_readings;

SELECT count(*) AS total_readings,
       pg_size_pretty(pg_total_relation_size('sensor_readings')) AS table_size,
       pg_size_pretty(pg_relation_size('ix_sensor_readings_lookup')) AS index_size
FROM sensor_readings;

-- ------------------------------------------------- the query that matters
-- "Show me this machine's vibration over the last 24 hours" -- the trend
-- chart, run on every machine detail page view.
\echo ''
\echo '=== WITH the composite index ==='
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT recorded_at, value
FROM sensor_readings
WHERE machine_id = '00000000-0000-0000-0000-0000000000b3'
  AND sensor_code = 'VIBRATION_RMS'
  AND recorded_at >= timestamptz '2026-01-05 00:00:00+00'
  AND recorded_at <  timestamptz '2026-01-06 00:00:00+00'
ORDER BY recorded_at DESC;

-- Same query with the index disabled, to measure what it is actually buying.
-- enable_indexscan=off forces the planner to show the alternative rather than
-- us guessing at it.
\echo ''
\echo '=== WITHOUT index scans (forced sequential) ==='
SET enable_indexscan = off;
SET enable_bitmapscan = off;
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT recorded_at, value
FROM sensor_readings
WHERE machine_id = '00000000-0000-0000-0000-0000000000b3'
  AND sensor_code = 'VIBRATION_RMS'
  AND recorded_at >= timestamptz '2026-01-05 00:00:00+00'
  AND recorded_at <  timestamptz '2026-01-06 00:00:00+00'
ORDER BY recorded_at DESC;
RESET enable_indexscan;
RESET enable_bitmapscan;

-- ------------------------------------------- does column order matter?
-- A naive index would lead with recorded_at. This shows why equality
-- predicates must come before the range predicate.
\echo ''
\echo '=== Alternative column order: (recorded_at, machine_id, sensor_code) ==='
CREATE INDEX IF NOT EXISTS ix_bench_time_first
    ON sensor_readings (recorded_at DESC, machine_id, sensor_code);
ANALYZE sensor_readings;

EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT /*+ */ recorded_at, value
FROM sensor_readings
WHERE machine_id = '00000000-0000-0000-0000-0000000000b3'
  AND sensor_code = 'VIBRATION_RMS'
  AND recorded_at >= timestamptz '2026-01-05 00:00:00+00'
  AND recorded_at <  timestamptz '2026-01-06 00:00:00+00'
ORDER BY recorded_at DESC;

SELECT pg_size_pretty(pg_relation_size('ix_bench_time_first')) AS time_first_index_size;
DROP INDEX IF EXISTS ix_bench_time_first;

-- ----------------------------------------------------- latest-value query
-- "What is this machine reading right now" -- the dashboard tile. DESC in the
-- index is what makes this a single index lookup rather than a sort.
\echo ''
\echo '=== Latest reading per sensor (dashboard tile) ==='
EXPLAIN (ANALYZE, BUFFERS, COSTS OFF)
SELECT DISTINCT ON (sensor_code) sensor_code, recorded_at, value
FROM sensor_readings
WHERE machine_id = '00000000-0000-0000-0000-0000000000b3'
ORDER BY sensor_code, recorded_at DESC;

\echo ''
\echo 'Benchmark complete. Record both plans in docs/adr/0003-long-format-sensor-storage.md'
