"""Feature extraction tests."""

from __future__ import annotations

import math

import pytest

from machinaguard_ml.features import (
    FEATURE_SUFFIXES,
    SensorWindow,
    build_vector,
    extract,
    feature_names,
)


def test_basic_statistics():
    window = SensorWindow(sensor_code="TEMPERATURE", values=(10.0, 20.0, 30.0))
    features = extract(window)

    assert features["temperature_mean"] == pytest.approx(20.0)
    assert features["temperature_min"] == pytest.approx(10.0)
    assert features["temperature_max"] == pytest.approx(30.0)
    assert features["temperature_range"] == pytest.approx(20.0)


def test_slope_detects_a_rising_trend():
    """The feature that separates degradation from noise.

    A machine whose vibration is high but flat has a problem that already
    happened. One whose vibration is climbing has a problem arriving, which is
    the only one worth a work order in advance.
    """
    rising = SensorWindow(sensor_code="VIBRATION_RMS", values=(2.0, 2.5, 3.0, 3.5))
    assert extract(rising)["vibration_rms_slope"] == pytest.approx(0.5)

    falling = SensorWindow(sensor_code="VIBRATION_RMS", values=(3.5, 3.0, 2.5, 2.0))
    assert extract(falling)["vibration_rms_slope"] == pytest.approx(-0.5)

    flat = SensorWindow(sensor_code="VIBRATION_RMS", values=(3.0, 3.0, 3.0, 3.0))
    assert extract(flat)["vibration_rms_slope"] == pytest.approx(0.0)


def test_single_reading_has_no_trend():
    """A newly registered machine must not be an anomaly for lack of history."""
    window = SensorWindow(sensor_code="CURRENT", values=(5.0,))
    assert extract(window)["current_slope"] == 0.0


def test_baseline_z_uses_the_machines_own_normal():
    """Per-machine standardisation, not fleet-wide.

    Two identical mills idle at different temperatures depending on where they
    sit on the floor. A fleet threshold flags the hot corner every day.
    """
    window = SensorWindow(
        sensor_code="TEMPERATURE",
        values=(70.0, 70.0, 70.0),
        baseline_mean=62.0,
        baseline_std=2.0,
    )
    assert extract(window)["temperature_baseline_z"] == pytest.approx(4.0)


def test_missing_baseline_yields_zero_not_nan():
    """No baseline yet is normal for a new machine.

    NaN here would propagate into the anomaly score and compare false against
    every threshold, so the machine would silently stop being evaluated.
    """
    window = SensorWindow(sensor_code="TEMPERATURE", values=(70.0, 71.0))
    features = extract(window)
    assert features["temperature_baseline_z"] == 0.0
    assert features["temperature_baseline_delta"] == 0.0
    assert not math.isnan(features["temperature_baseline_z"])


def test_zero_baseline_std_does_not_divide_by_zero():
    window = SensorWindow(
        sensor_code="RPM", values=(1500.0,), baseline_mean=1500.0, baseline_std=0.0
    )
    assert extract(window)["rpm_baseline_z"] == 0.0


def test_empty_window_is_rejected():
    with pytest.raises(ValueError, match="at least one reading"):
        SensorWindow(sensor_code="TEMPERATURE", values=())


def test_feature_names_are_sorted_and_stable():
    """Order is part of the model contract.

    The model is trained on this order and scored on it. If the order depended
    on how the rows came back from the database, a retrain could silently
    permute the columns and every subsequent score would be computed from the
    wrong features while still looking like a number.
    """
    names = feature_names(("TEMPERATURE", "CURRENT"))
    assert names == feature_names(("CURRENT", "TEMPERATURE"))
    assert names[: len(FEATURE_SUFFIXES)] == tuple(
        f"current_{suffix}" for suffix in FEATURE_SUFFIXES
    )


def test_missing_sensor_is_zero_filled_not_fatal():
    """Sensors drop out in real factories and the rest still matter."""
    expected = feature_names(("TEMPERATURE", "VIBRATION_RMS"))
    vector = build_vector(
        [SensorWindow(sensor_code="TEMPERATURE", values=(65.0, 66.0))], expected
    )

    assert len(vector) == len(expected)
    vibration_index = expected.index("vibration_rms_mean")
    assert vector[vibration_index] == 0.0
    assert vector[expected.index("temperature_mean")] == pytest.approx(65.5)
