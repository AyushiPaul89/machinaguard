# ADR-0003 — Store sensor readings long-format, derive a wide feature table

- **Status:** Proposed — ⚠️ **derive this yourselves in Phase 3 before accepting**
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

## Validation required

Before this ADR is accepted, Phase 3 must produce real numbers:

1. Generate ~500k readings.
2. `EXPLAIN ANALYZE` a 7-day single-sensor range query **with and without** the composite index.
3. Record both timings in this file.

> Replace this line with the measured result, e.g. *"7-day range query: 2.4 s sequential scan → 18 ms index scan."* A measured number is worth more in an interview than any amount of reasoning about indexes.

## Revisit if

- `sensor_readings` exceeds ~20M rows → add monthly range partitioning.
- Chart queries exceed 1 s at realistic volume → consider continuous aggregates or TimescaleDB.
- The feature set stabilises → promote hot JSONB keys to real indexed columns.
