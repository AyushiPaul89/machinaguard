# ADR-0003 — Store sensor readings long-format, derive a wide feature table

- **Status:** Accepted — validated by measurement, see Validation below
- **Date:** 2026-12-14
- **Deciders:** both team members

> **Note to the team:** debate this on paper first, before reading the Decision section. Reaching the conclusion independently is worth more than being handed it, and you will defend it far better in an interview. Then come back and see whether you agree.

## Context

Sensor readings are the highest-volume data in the system: 50 machines × 5 sensors × 1 reading/minute ≈ **360,000 rows per day**, and they are read constantly by charts and by the ML pipeline.

Two product requirements constrain the design:

1. **Not every machine has every sensor.** A lathe and a mill carry different instrumentation.
2. **Sensor configurations must be extensible later** without a migration for every new sensor type.

Two access patterns pull in opposite directions:

- **Charts** want one sensor over a long time range, downsampled.
- **ML** wants all sensors for one 5-minute window, side by side.

## Decision

**Store raw readings long-format:**

```
sensor_readings(id, machine_id, sensor_code, recorded_at, value, quality, batch_id)
UNIQUE (machine_id, sensor_code, recorded_at)
INDEX  (machine_id, sensor_code, recorded_at DESC)
```

**Then pay the pivot cost once**, in a scheduled job that writes a **wide, derived `feature_windows` table** with a JSONB `features` column, which ML and the dashboard read.

This is a deliberate denormalisation of the read path, not an accident.

## Consequences

**Positive**

- Adding a sensor type is **data, not a migration** — exactly what requirement 2 asks for.
- Sparse instrumentation costs nothing; a machine without a pressure sensor simply has no pressure rows, rather than a permanently NULL column.
- The composite index serves the chart access pattern directly.
- `UNIQUE (machine_id, sensor_code, recorded_at)` makes re-upload idempotent for free, satisfying story C3.
- `feature_windows.features` as JSONB means the feature set can change — and it will, roughly five times — with **zero migrations**. `feature_version` keeps older rows interpretable.
- Aggregation happens in SQL window functions rather than in Java, which is both faster and a better thing to have written.

**Negative**

- Roughly 3–5× more rows than a wide table, and the `sensor_code` string repeats on every row. Acceptable at our volume; mitigated later by monthly partitioning if it exceeds ~20M rows.
- Any query wanting multiple sensors together must pivot. This is precisely why `feature_windows` exists — but it means a second table to keep consistent, and a scheduled job that must be idempotent.
- Derived data can drift from source data if the job fails silently. Needs monitoring.

**Neutral**

- Two tables instead of one, with a clear division: `sensor_readings` is the system of record, `feature_windows` is a cache that can be rebuilt from it at any time.

## Alternatives considered

### Wide table — one column per sensor (rejected)

```
sensor_readings(machine_id, recorded_at, temperature, vibration, current, rpm, pressure)
```

Simpler, more compact, and ideal for ML with no pivot. Rejected because it fails **both** product requirements: a new sensor type needs a schema migration, and machines lacking a sensor store NULL forever. It also forces a judgement call about which sensors are "core" that we have no basis to make yet.

### Long format only, pivot on every read (rejected)

Avoids the second table. Rejected because the ML pipeline would re-pivot the same windows repeatedly, and the dashboard's fleet query would become expensive. Computing the pivot once per window and reusing it is strictly better.

### JSONB blob per timestamp (rejected)

`readings(machine_id, recorded_at, values JSONB)`. Flexible, but loses per-sensor indexing, making the chart query — the single most frequent query in the product — require a full scan or a GIN index with worse selectivity.

### TimescaleDB (rejected for MVP)

Purpose-built for this. Rejected because plain Postgres with the right composite index handles tens of millions of rows comfortably, and adding an extension means a non-standard image, a constrained hosting choice, and a dependency we cannot yet justify. Native declarative partitioning is the cheaper next step if we outgrow plain tables.

## Validation

Measured on 2026-12-14 against PostgreSQL 16 with **500,000 readings**
(10 machines x 5 sensors x 10,000 points), table 151 MB, index 49 MB.
Reproduce with `scripts/benchmark/index_benchmark.sql`.

### The query that matters: 24-hour single-sensor trend

| Configuration | Plan | Execution | Buffers |
|---|---|---|---|
| With `ix_sensor_readings_lookup` | Bitmap Index Scan | **2.601 ms** | 822 |
| Index scans disabled | Parallel Seq Scan | **32.186 ms** | 5,630 |

The index is worth **12x** on execution time and **6.8x** on buffers read. The
sequential plan discards 166,187 rows by filter to return 1,440; the index
touches 22 buffers to find the same rows.

12x is a smaller multiple than one might expect, because 500k rows still fits
in shared buffers — every scan above is `shared hit`, none went to disk. The
gap widens sharply once the table exceeds memory, which is the realistic
production case and the reason the index matters more than this number
suggests, not less.

### Column order is not arbitrary

A second index leading with the range predicate,
`(recorded_at DESC, machine_id, sensor_code)`, was created alongside the first
and the query re-planned. **The planner ignored it** and still chose
`ix_sensor_readings_lookup` (2.276 ms). Equality predicates must precede the
range predicate: a B-tree can only range-scan on its trailing column, so
leading with `recorded_at` forces every machine's rows in the window to be
examined.

That settles the open question in Consequences, and it is a better answer than
the reasoning alone: the planner was given both options and rejected the naive
one.

### A problem this benchmark found

The dashboard tile query -- latest value per sensor for one machine, written as
`DISTINCT ON (sensor_code) ... ORDER BY sensor_code, recorded_at DESC` --
executes in **95.770 ms**. It sorts 50,000 rows to return 5.

For a dashboard showing 10 machines that is roughly one second, against a p95
budget of 300 ms for the whole request in `docs/PRD.md`. **This is a real
defect, found before any UI existed to expose it.**

`DISTINCT ON` cannot use the index's DESC ordering to stop early; it must read
every reading for the machine. The fix is a lateral join taking one row per
sensor, which turns 50,000 rows into 5 index lookups:

```sql
SELECT s.sensor_code, r.recorded_at, r.value
FROM machine_sensors s
CROSS JOIN LATERAL (
    SELECT recorded_at, value
    FROM sensor_readings
    WHERE machine_id = s.machine_id AND sensor_code = s.sensor_code
    ORDER BY recorded_at DESC
    LIMIT 1
) r
WHERE s.machine_id = :machineId;
```

Tracked for Phase 9, where the dashboard is built. Not fixed here because the
endpoint does not exist yet and a fix without a test that demonstrates the
regression is not worth committing.

## Revisit if

- `sensor_readings` exceeds ~20M rows → add monthly range partitioning.
- Chart queries exceed 1 s at realistic volume → consider continuous aggregates or TimescaleDB.
- The feature set stabilises → promote hot JSONB keys to real indexed columns.
