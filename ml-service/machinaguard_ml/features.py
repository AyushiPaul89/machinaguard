"""Feature extraction from raw sensor readings.

One window of readings for one machine becomes one row of features. The
feature set is fixed and ordered: the model is trained on this order and
scored on this order, and a silent reordering between the two would produce
confident nonsense rather than an error.

Why these features. A single instantaneous reading says almost nothing about
machine health -- a vibration spike is as likely to be someone dropping a
spanner as a failing bearing. What distinguishes degradation is its shape over
time: the mean drifts up, the spread widens, and the trend is persistently
positive. Each feature below captures one of those, so the model can separate a
machine that is getting worse from one that is merely noisy.
"""

from __future__ import annotations

from dataclasses import dataclass

import numpy as np

# The order is part of the model contract. Appending is safe; inserting or
# reordering invalidates every stored model, so FEATURE_ORDER is also written
# into the model metadata and checked at load time.
FEATURE_SUFFIXES: tuple[str, ...] = (
    "mean",
    "std",
    "min",
    "max",
    "range",
    "slope",
    "baseline_delta",
    "baseline_z",
)


@dataclass(frozen=True)
class SensorWindow:
    """Readings for one sensor over one window, oldest first."""

    sensor_code: str
    values: tuple[float, ...]
    baseline_mean: float | None = None
    baseline_std: float | None = None

    def __post_init__(self) -> None:
        if not self.values:
            raise ValueError(f"{self.sensor_code}: a window needs at least one reading")


def _slope_per_sample(values: np.ndarray) -> float:
    """Least-squares gradient in units per sample.

    Expressed per sample rather than per second so that it does not change
    meaning when the sampling interval does. A single reading has no trend, so
    it reports zero rather than failing: a machine that has just been
    registered should not be an anomaly for want of history.
    """
    if values.size < 2:
        return 0.0
    x = np.arange(values.size, dtype=np.float64)
    x_centred = x - x.mean()
    denominator = float((x_centred**2).sum())
    if denominator == 0.0:
        return 0.0
    return float((x_centred * (values - values.mean())).sum() / denominator)


def extract(window: SensorWindow) -> dict[str, float]:
    """One sensor window to its named features."""
    values = np.asarray(window.values, dtype=np.float64)
    mean = float(values.mean())
    std = float(values.std(ddof=0))

    baseline_mean = window.baseline_mean
    baseline_delta = 0.0 if baseline_mean is None else mean - baseline_mean

    # Standardised against this machine's own healthy normal, not a global one.
    # Two CNC mills of the same model idle at different temperatures depending
    # on where they sit on the floor, so a fleet-wide threshold flags the hot
    # corner of the factory every day and learns nothing.
    baseline_std = window.baseline_std
    if baseline_mean is None or baseline_std is None or baseline_std <= 0.0:
        baseline_z = 0.0
    else:
        baseline_z = (mean - baseline_mean) / baseline_std

    prefix = window.sensor_code.lower()
    return {
        f"{prefix}_mean": mean,
        f"{prefix}_std": std,
        f"{prefix}_min": float(values.min()),
        f"{prefix}_max": float(values.max()),
        f"{prefix}_range": float(values.max() - values.min()),
        f"{prefix}_slope": _slope_per_sample(values),
        f"{prefix}_baseline_delta": baseline_delta,
        f"{prefix}_baseline_z": float(baseline_z),
    }


def feature_names(sensor_codes: tuple[str, ...]) -> tuple[str, ...]:
    """The full ordered feature vector for a set of sensors.

    Sorted by sensor code so that the same set of sensors always yields the
    same order regardless of the order they arrived in from the database.
    """
    names: list[str] = []
    for code in sorted(sensor_codes):
        prefix = code.lower()
        names.extend(f"{prefix}_{suffix}" for suffix in FEATURE_SUFFIXES)
    return tuple(names)


def build_vector(
    windows: list[SensorWindow], expected: tuple[str, ...]
) -> tuple[float, ...]:
    """Assemble one feature row in the exact order the model expects.

    A sensor present in `expected` but missing from `windows` yields zeros
    rather than an error. Sensors genuinely drop out -- a cable works loose, a
    gateway restarts -- and refusing to score the machine at all would hide the
    other five sensors that are still reporting a problem.
    """
    computed: dict[str, float] = {}
    for window in windows:
        computed.update(extract(window))
    return tuple(computed.get(name, 0.0) for name in expected)
