"""Sensor codes and their physical envelopes.

Codes mirror `sensor_definitions.code` in V7__seed_reference.sql. They must
stay in step -- ingestion rejects a reading whose sensor_code is not
configured for the machine.
"""

from __future__ import annotations

from dataclasses import dataclass
from enum import StrEnum


class SensorCode(StrEnum):
    TEMPERATURE = "TEMPERATURE"
    VIBRATION_RMS = "VIBRATION_RMS"
    SPINDLE_CURRENT = "SPINDLE_CURRENT"
    RPM = "RPM"
    PRESSURE = "PRESSURE"


@dataclass(frozen=True)
class SensorEnvelope:
    """Healthy operating point and the physical limits of a sensor.

    `hard_min`/`hard_max` are clamps, not alarm thresholds. Alarm thresholds
    are per-machine and live in `machine_sensors`.
    """

    code: SensorCode
    unit: str
    healthy_mean: float
    noise_std: float
    hard_min: float
    hard_max: float

    def clamp(self, value: float) -> float:
        return max(self.hard_min, min(self.hard_max, value))


# Envelopes for a mid-size vertical machining centre under normal load.
CNC_MILL_ENVELOPES: dict[SensorCode, SensorEnvelope] = {
    SensorCode.TEMPERATURE: SensorEnvelope(
        SensorCode.TEMPERATURE, "°C", healthy_mean=62.0, noise_std=0.8, hard_min=15.0, hard_max=130.0
    ),
    SensorCode.VIBRATION_RMS: SensorEnvelope(
        SensorCode.VIBRATION_RMS, "mm/s", healthy_mean=2.0, noise_std=0.12, hard_min=0.0, hard_max=25.0
    ),
    SensorCode.SPINDLE_CURRENT: SensorEnvelope(
        SensorCode.SPINDLE_CURRENT, "A", healthy_mean=18.0, noise_std=0.6, hard_min=0.0, hard_max=80.0
    ),
    SensorCode.RPM: SensorEnvelope(
        SensorCode.RPM, "rpm", healthy_mean=8000.0, noise_std=45.0, hard_min=0.0, hard_max=14000.0
    ),
    SensorCode.PRESSURE: SensorEnvelope(
        SensorCode.PRESSURE, "bar", healthy_mean=120.0, noise_std=2.0, hard_min=0.0, hard_max=300.0
    ),
}
