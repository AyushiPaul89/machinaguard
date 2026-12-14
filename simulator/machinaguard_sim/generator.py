"""Reading generation.

Produces a deterministic series of sensor readings for one machine under one
scenario. Determinism matters twice over: reproducible training sets, and
reproducible demos.
"""

from __future__ import annotations

from collections.abc import Iterator
from dataclasses import dataclass
from datetime import UTC, datetime, timedelta

import numpy as np

from .scenarios import Scenario
from .sensors import CNC_MILL_ENVELOPES, SensorCode, SensorEnvelope


@dataclass(frozen=True)
class Reading:
    machine_code: str
    sensor_code: str
    recorded_at: datetime
    value: float

    def as_csv_row(self) -> str:
        return (
            f"{self.recorded_at.isoformat()},{self.machine_code},"
            f"{self.sensor_code},{self.value:.4f}"
        )

    def as_dict(self) -> dict[str, object]:
        return {
            "machineCode": self.machine_code,
            "sensorCode": self.sensor_code,
            "recordedAt": self.recorded_at.isoformat(),
            "value": round(self.value, 4),
        }


@dataclass(frozen=True)
class RunSpec:
    """One simulation run."""

    machine_code: str
    scenario: Scenario
    start: datetime
    duration: timedelta
    interval_seconds: int = 60
    seed: int = 42
    sensors: tuple[SensorCode, ...] = tuple(CNC_MILL_ENVELOPES)
    shift_pattern: bool = True
    dropout_rate: float = 0.002

    @property
    def sample_count(self) -> int:
        return max(1, int(self.duration.total_seconds() // self.interval_seconds))


def _shift_multiplier(timestamps: np.ndarray, hours: np.ndarray) -> np.ndarray:
    """Duty factor by hour of day and day of week.

    Real plants idle overnight and at weekends. A model trained only on
    continuous full-load data will flag every Monday morning as an anomaly.
    """
    weekday = timestamps
    duty = np.ones_like(hours, dtype=float)
    duty = np.where((hours >= 22) | (hours < 6), 0.25, duty)  # night shift idle
    duty = np.where((hours >= 6) & (hours < 8), 0.70, duty)  # ramp up
    duty = np.where(weekday >= 5, duty * 0.15, duty)  # weekend
    return duty


class ReadingGenerator:
    """Generates readings for a single machine under a single scenario."""

    def __init__(self, spec: RunSpec, envelopes: dict[SensorCode, SensorEnvelope] | None = None):
        self.spec = spec
        # `is None`, not `or`: an empty dict is falsy and would silently fall
        # back to the defaults, hiding a misconfiguration.
        self.envelopes = CNC_MILL_ENVELOPES if envelopes is None else envelopes
        missing = set(spec.sensors) - set(self.envelopes)
        if missing:
            raise ValueError(f"No envelope defined for sensors: {sorted(missing)}")

    def _timestamps(self) -> list[datetime]:
        step = timedelta(seconds=self.spec.interval_seconds)
        return [self.spec.start + i * step for i in range(self.spec.sample_count)]

    def _series(self) -> dict[SensorCode, np.ndarray]:
        """Compute every sensor's full series, including coupling."""
        n = self.spec.sample_count
        rng = np.random.default_rng(self.spec.seed)
        progress = np.linspace(0.0, 1.0, n, dtype=float)

        timestamps = self._timestamps()
        hours = np.array([t.hour for t in timestamps], dtype=float)
        weekdays = np.array([t.weekday() for t in timestamps], dtype=float)
        duty = (
            _shift_multiplier(weekdays, hours)
            if self.spec.shift_pattern
            else np.ones(n, dtype=float)
        )

        # 1. Primary trajectories -- the scenario's own deviation per sensor.
        deltas: dict[SensorCode, np.ndarray] = {}
        for code in self.spec.sensors:
            # Each sensor gets its own RNG stream so adding a sensor does not
            # change the values of the others for the same seed.
            sensor_rng = np.random.default_rng(self.spec.seed + hash(code) % 10_000)
            deltas[code] = self.spec.scenario.trajectory_for(code)(progress, sensor_rng)

        # 2. Coupling -- a driving sensor's deviation bleeds into others.
        coupled = {code: delta.copy() for code, delta in deltas.items()}
        for (source, target), factor in self.spec.scenario.couples.items():
            if source in deltas and target in coupled:
                coupled[target] = coupled[target] + factor * deltas[source]

        # 3. Compose: healthy baseline scaled by duty, plus deviation, plus noise.
        series: dict[SensorCode, np.ndarray] = {}
        for code in self.spec.sensors:
            env = self.envelopes[code]
            noise = rng.normal(0.0, env.noise_std, size=n)
            # Idle machines sit near ambient for temperature, near zero for the rest.
            idle_floor = 22.0 if code is SensorCode.TEMPERATURE else 0.0
            active = env.healthy_mean * duty + idle_floor * (1.0 - duty)
            raw = active + coupled[code] * duty + noise
            series[code] = np.clip(raw, env.hard_min, env.hard_max)

        return series

    def generate(self) -> Iterator[Reading]:
        series = self._series()
        timestamps = self._timestamps()
        rng = np.random.default_rng(self.spec.seed + 991)

        for index, moment in enumerate(timestamps):
            for code in self.spec.sensors:
                # Occasional dropped readings -- real telemetry has gaps, and the
                # pipeline must handle them rather than assume a dense series.
                if self.spec.dropout_rate and rng.random() < self.spec.dropout_rate:
                    continue
                yield Reading(
                    machine_code=self.spec.machine_code,
                    sensor_code=str(code),
                    recorded_at=moment,
                    value=float(series[code][index]),
                )

    def failure_at(self) -> datetime | None:
        """When the simulated failure occurs, for labelling supervised data."""
        if not self.spec.scenario.leads_to_failure:
            return None
        return self.spec.start + self.spec.duration


def backfill(
    machine_code: str,
    scenario: Scenario,
    days: float,
    interval_seconds: int = 60,
    seed: int = 42,
    end: datetime | None = None,
    **kwargs: object,
) -> ReadingGenerator:
    """Build a generator covering `days` of history ending now (or at `end`)."""
    duration = timedelta(days=days)
    finish = end or datetime.now(UTC)
    spec = RunSpec(
        machine_code=machine_code,
        scenario=scenario,
        start=finish - duration,
        duration=duration,
        interval_seconds=interval_seconds,
        seed=seed,
        **kwargs,  # type: ignore[arg-type]
    )
    return ReadingGenerator(spec)
