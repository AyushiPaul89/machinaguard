"""Anomaly model tests.

The important one is test_detects_bearing_degradation_and_names_the_sensor. A
model that produces a number is easy; a model that produces the *right* number
and can say which sensor drove it is the thing the product actually needs, and
is what these assert.
"""

from __future__ import annotations

import numpy as np
import pytest

from machinaguard_ml.anomaly import (
    MIN_TRAINING_WINDOWS,
    AnomalyModel,
    InsufficientTrainingData,
)
from machinaguard_ml.features import SensorWindow, build_vector, feature_names

SENSORS = ("VIBRATION_RMS", "TEMPERATURE")
FEATURES = feature_names(SENSORS)


def _normal_window(rng: np.random.Generator) -> list[SensorWindow]:
    """A healthy machine: steady values with ordinary measurement noise."""
    return [
        SensorWindow(
            sensor_code="VIBRATION_RMS",
            values=tuple(rng.normal(2.0, 0.08, 12)),
            baseline_mean=2.0,
            baseline_std=0.08,
        ),
        SensorWindow(
            sensor_code="TEMPERATURE",
            values=tuple(rng.normal(62.0, 0.5, 12)),
            baseline_mean=62.0,
            baseline_std=0.5,
        ),
    ]


def _degrading_window(rng: np.random.Generator) -> list[SensorWindow]:
    """A failing bearing: vibration elevated and climbing, temperature following.

    This is the shape the simulator produces for bearing_degradation, and the
    physical coupling is real -- friction from a failing bearing shows up as
    heat as well as vibration.
    """
    return [
        SensorWindow(
            sensor_code="VIBRATION_RMS",
            values=tuple(np.linspace(4.6, 5.4, 12) + rng.normal(0, 0.05, 12)),
            baseline_mean=2.0,
            baseline_std=0.08,
        ),
        SensorWindow(
            sensor_code="TEMPERATURE",
            values=tuple(np.linspace(68.0, 70.0, 12) + rng.normal(0, 0.3, 12)),
            baseline_mean=62.0,
            baseline_std=0.5,
        ),
    ]


def _training_rows(count: int, seed: int = 7) -> np.ndarray:
    rng = np.random.default_rng(seed)
    return np.asarray(
        [build_vector(_normal_window(rng), FEATURES) for _ in range(count)],
        dtype=np.float64,
    )


def test_refuses_to_fit_on_too_little_history():
    """Better to report no model than to ship one that calls everything normal.

    A forest fitted on a handful of windows has not seen enough of normal to
    recognise abnormal, but it still returns scores -- so it looks like it is
    working while being blind.
    """
    rows = _training_rows(50)
    with pytest.raises(InsufficientTrainingData, match="below the"):
        AnomalyModel.fit(FEATURES, rows)


def test_normal_operation_is_not_flagged():
    model = AnomalyModel.fit(FEATURES, _training_rows(MIN_TRAINING_WINDOWS))
    rng = np.random.default_rng(99)

    flagged = sum(
        model.score(build_vector(_normal_window(rng), FEATURES)).is_anomaly
        for _ in range(100)
    )

    # Contamination is set to 2%, so a handful of false positives on unseen
    # normal data is expected and correct. A detector that never fires on
    # normal data is usually one that never fires at all.
    assert flagged <= 10, f"{flagged}/100 healthy windows flagged -- too noisy to trust"


def test_detects_bearing_degradation_and_names_the_sensor():
    """End to end: degradation is flagged, and the explanation is correct.

    Naming the sensor is the part that makes the output usable. "Anomaly score
    0.82" sends a technician to look at the whole machine; "vibration is 30
    standard deviations above this machine's normal" sends them to the bearing.
    """
    model = AnomalyModel.fit(FEATURES, _training_rows(MIN_TRAINING_WINDOWS))
    rng = np.random.default_rng(123)

    scored = model.score(build_vector(_degrading_window(rng), FEATURES))

    assert scored.is_anomaly, "a failing bearing must be flagged"

    top = scored.top_contributions(limit=3)
    drivers = {contribution.feature for contribution in top}
    assert any(
        name.startswith("vibration_rms") for name in drivers
    ), f"vibration should drive this, got {drivers}"

    vibration_mean = next(
        c for c in scored.contributions if c.feature == "vibration_rms_mean"
    )
    assert vibration_mean.deviation > 5.0


def test_healthy_scores_below_degraded():
    """The ordering is what the health score depends on being monotonic."""
    model = AnomalyModel.fit(FEATURES, _training_rows(MIN_TRAINING_WINDOWS))
    rng = np.random.default_rng(321)

    healthy = model.score(build_vector(_normal_window(rng), FEATURES)).anomaly_score
    degraded = model.score(build_vector(_degrading_window(rng), FEATURES)).anomaly_score

    assert degraded > healthy


def test_scores_are_reproducible():
    """A retrain must not silently move every machine's score.

    Without a fixed random_state, two fits on identical data give different
    models, and nobody can tell whether a machine changed or the model did.
    """
    rows = _training_rows(MIN_TRAINING_WINDOWS)
    rng = np.random.default_rng(555)
    row = build_vector(_degrading_window(rng), FEATURES)

    first = AnomalyModel.fit(FEATURES, rows).score(row).anomaly_score
    second = AnomalyModel.fit(FEATURES, rows).score(row).anomaly_score

    assert first == pytest.approx(second)


def test_wrong_feature_count_is_rejected():
    """Adding a sensor changes the vector; scoring the old model must not guess."""
    model = AnomalyModel.fit(FEATURES, _training_rows(MIN_TRAINING_WINDOWS))
    with pytest.raises(ValueError, match="features supplied"):
        model.score((1.0, 2.0, 3.0))


def test_constant_feature_never_ranks():
    """A feature that never varied carries no information about this window."""
    rows = _training_rows(MIN_TRAINING_WINDOWS)
    constant_index = FEATURES.index("temperature_baseline_delta")
    rows[:, constant_index] = 0.0

    model = AnomalyModel.fit(FEATURES, rows)
    rng = np.random.default_rng(77)
    scored = model.score(build_vector(_normal_window(rng), FEATURES))

    contribution = next(
        c for c in scored.contributions if c.feature == "temperature_baseline_delta"
    )
    assert contribution.deviation == 0.0
