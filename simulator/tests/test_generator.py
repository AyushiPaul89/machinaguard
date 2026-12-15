"""Tests for reading generation.

These assert *physical* properties of the output, not just that it runs.
A generator that produces plausible-looking noise with no real degradation
signal would pass a smoke test and silently ruin every downstream ML phase.
"""

from __future__ import annotations

from datetime import UTC, datetime, timedelta

import pytest

from machinaguard_sim.generator import Reading, ReadingGenerator, RunSpec, backfill
from machinaguard_sim.scenarios import SCENARIOS, get_scenario
from machinaguard_sim.sensors import CNC_MILL_ENVELOPES, SensorCode

START = datetime(2026, 1, 6, 0, 0, tzinfo=UTC)  # a Tuesday


def make_spec(scenario_name: str = "normal", **overrides) -> RunSpec:
    defaults = {
        "machine_code": "CNC-004",
        "scenario": get_scenario(scenario_name),
        "start": START,
        "duration": timedelta(days=7),
        "interval_seconds": 300,
        "seed": 42,
        "shift_pattern": False,
        "dropout_rate": 0.0,
    }
    defaults.update(overrides)
    return RunSpec(**defaults)  # type: ignore[arg-type]


def values_for(readings: list[Reading], code: SensorCode) -> list[float]:
    return [r.value for r in readings if r.sensor_code == str(code)]


# ----------------------------------------------------------------- determinism


def test_same_seed_produces_identical_output():
    a = list(ReadingGenerator(make_spec(seed=7)).generate())
    b = list(ReadingGenerator(make_spec(seed=7)).generate())
    assert [r.value for r in a] == [r.value for r in b]


def test_different_seed_produces_different_output():
    a = list(ReadingGenerator(make_spec(seed=7)).generate())
    b = list(ReadingGenerator(make_spec(seed=8)).generate())
    assert [r.value for r in a] != [r.value for r in b]


def test_adding_a_sensor_does_not_change_the_others():
    """Each sensor draws from its own RNG stream, so the set of sensors
    requested must not perturb values of the sensors common to both runs."""
    few = make_spec(sensors=(SensorCode.TEMPERATURE, SensorCode.VIBRATION_RMS))
    many = make_spec(
        sensors=(SensorCode.TEMPERATURE, SensorCode.VIBRATION_RMS, SensorCode.PRESSURE)
    )
    a = values_for(list(ReadingGenerator(few).generate()), SensorCode.VIBRATION_RMS)
    b = values_for(list(ReadingGenerator(many).generate()), SensorCode.VIBRATION_RMS)
    assert a == b


# ------------------------------------------------------------ physical shape


def test_normal_scenario_has_no_sustained_trend():
    readings = list(ReadingGenerator(make_spec("normal")).generate())
    vib = values_for(readings, SensorCode.VIBRATION_RMS)
    first_tenth = sum(vib[: len(vib) // 10]) / (len(vib) // 10)
    last_tenth = sum(vib[-len(vib) // 10 :]) / (len(vib) // 10)
    assert abs(last_tenth - first_tenth) < 0.15, "normal operation must not drift"


def test_bearing_degradation_raises_vibration_substantially():
    readings = list(ReadingGenerator(make_spec("bearing_degradation")).generate())
    vib = values_for(readings, SensorCode.VIBRATION_RMS)
    start = sum(vib[:20]) / 20
    end = sum(vib[-20:]) / 20
    assert end > start * 2.0, f"expected a clear rise, got {start:.2f} -> {end:.2f}"


def test_bearing_degradation_accelerates_rather_than_rising_linearly():
    """The exponential shape is the point -- a linear rise would be caught by a
    simple threshold and would make the ML phase pointless."""
    readings = list(ReadingGenerator(make_spec("bearing_degradation")).generate())
    vib = values_for(readings, SensorCode.VIBRATION_RMS)
    third = len(vib) // 3
    first_third_rise = sum(vib[third - 10 : third]) / 10 - sum(vib[:10]) / 10
    last_third_rise = sum(vib[-10:]) / 10 - sum(vib[-third : -third + 10]) / 10
    assert last_third_rise > first_third_rise * 2


@pytest.mark.parametrize(
    ("scenario", "driver", "coupled"),
    [
        ("bearing_degradation", SensorCode.VIBRATION_RMS, SensorCode.TEMPERATURE),
        ("bearing_degradation", SensorCode.VIBRATION_RMS, SensorCode.SPINDLE_CURRENT),
        ("overheating", SensorCode.TEMPERATURE, SensorCode.SPINDLE_CURRENT),
    ],
)
def test_coupling_bleeds_into_secondary_sensors(scenario, driver, coupled):
    """Without coupling, multivariate anomaly detection has no interaction to
    find and a per-sensor 3-sigma rule would perform just as well."""
    degraded = values_for(list(ReadingGenerator(make_spec(scenario)).generate()), coupled)
    baseline = values_for(list(ReadingGenerator(make_spec("normal")).generate()), coupled)
    assert sum(degraded[-20:]) / 20 > sum(baseline[-20:]) / 20


def test_sudden_failure_is_flat_until_the_step():
    readings = list(ReadingGenerator(make_spec("sudden_failure")).generate())
    vib = values_for(readings, SensorCode.VIBRATION_RMS)
    midpoint = sum(vib[len(vib) // 2 - 10 : len(vib) // 2 + 10]) / 20
    assert midpoint < 2.5, "must look healthy before the step"
    assert sum(vib[-5:]) / 5 > 8.0, "must jump at the end"


# ------------------------------------------------------------------- envelope


def test_values_never_exceed_physical_limits():
    for name in SCENARIOS:
        readings = list(ReadingGenerator(make_spec(name)).generate())
        for reading in readings:
            env = CNC_MILL_ENVELOPES[SensorCode(reading.sensor_code)]
            assert env.hard_min <= reading.value <= env.hard_max, (
                f"{name}/{reading.sensor_code} out of range: {reading.value}"
            )


def test_shift_pattern_lowers_night_output():
    spec = make_spec("normal", shift_pattern=True, interval_seconds=3600)
    readings = list(ReadingGenerator(spec).generate())
    night = [r.value for r in readings
             if r.sensor_code == str(SensorCode.RPM) and r.recorded_at.hour in (1, 2, 3)]
    day = [r.value for r in readings
           if r.sensor_code == str(SensorCode.RPM) and r.recorded_at.hour in (11, 12, 13)]
    assert sum(night) / len(night) < sum(day) / len(day) * 0.6


def test_dropout_removes_some_readings():
    dense = list(ReadingGenerator(make_spec(dropout_rate=0.0)).generate())
    sparse = list(ReadingGenerator(make_spec(dropout_rate=0.2)).generate())
    assert len(sparse) < len(dense)


# -------------------------------------------------------------------- plumbing


def test_sample_count_matches_duration_and_interval():
    spec = make_spec(duration=timedelta(hours=10), interval_seconds=600)
    assert spec.sample_count == 60


def test_unknown_scenario_is_rejected_with_available_names():
    with pytest.raises(ValueError, match="bearing_degradation"):
        get_scenario("does_not_exist")


def test_unknown_sensor_without_envelope_is_rejected():
    with pytest.raises(ValueError, match="No envelope"):
        ReadingGenerator(make_spec(), envelopes={})


def test_failure_timestamp_only_for_failure_scenarios():
    assert ReadingGenerator(make_spec("normal")).failure_at() is None
    assert ReadingGenerator(make_spec("bearing_degradation")).failure_at() == START + timedelta(days=7)


def test_backfill_ends_at_the_requested_moment():
    end = datetime(2026, 3, 1, tzinfo=UTC)
    gen = backfill("CNC-001", get_scenario("normal"), days=3, end=end)
    assert gen.spec.start == end - timedelta(days=3)


def test_csv_row_format_matches_the_ingestion_contract():
    reading = Reading("CNC-004", "TEMPERATURE", START, 62.1234)
    assert reading.as_csv_row() == "2026-01-06T00:00:00+00:00,CNC-004,TEMPERATURE,62.1234"


def test_api_payload_uses_camel_case_keys():
    payload = Reading("CNC-004", "TEMPERATURE", START, 62.1).as_dict()
    assert set(payload) == {"machineCode", "sensorCode", "recordedAt", "value"}
