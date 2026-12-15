"""Degradation scenarios.

A scenario describes how a machine's sensors deviate from their healthy
operating point as it progresses toward failure. `progress` runs 0.0 (healthy)
to 1.0 (failure point).

Two design rules, both deliberate:

1. Primary trajectories are *physical*, not random walks. Bearing wear produces
   an accelerating vibration rise, not noise with an upward drift.

2. Sensors are **coupled**. Rising vibration produces friction, which raises
   temperature and increases current draw. Independent per-sensor random walks
   look obviously fake to anyone who has seen real machine data, and -- more
   importantly -- coupling is what makes multivariate anomaly detection
   genuinely better than per-sensor thresholds. Without it, Isolation Forest
   has no interaction to find and a 3-sigma rule would do just as well.
"""

from __future__ import annotations

from collections.abc import Callable
from dataclasses import dataclass, field

import numpy as np

from .sensors import SensorCode

# A trajectory maps (progress array, rng) -> additive delta per sample.
Trajectory = Callable[[np.ndarray, np.random.Generator], np.ndarray]


def _flat(_progress: np.ndarray, _rng: np.random.Generator) -> np.ndarray:
    return np.zeros_like(_progress)


def _exponential_rise(peak: float, sharpness: float = 4.0) -> Trajectory:
    """Accelerating rise: slow, then sudden. The classic bearing-wear shape.

    Normalised so the delta is 0 at progress 0 and `peak` at progress 1.
    """

    def traj(progress: np.ndarray, _rng: np.random.Generator) -> np.ndarray:
        return peak * (np.expm1(sharpness * progress) / np.expm1(sharpness))

    return traj


def _linear_rise(peak: float) -> Trajectory:
    def traj(progress: np.ndarray, _rng: np.random.Generator) -> np.ndarray:
        return peak * progress

    return traj


def _sawtooth_rise(peak: float, cycles: int) -> Trajectory:
    """Upward ramp with periodic partial recovery -- a cooling cycle that is
    progressively losing effectiveness."""

    def traj(progress: np.ndarray, _rng: np.random.Generator) -> np.ndarray:
        envelope = peak * progress
        cycle = np.mod(progress * cycles, 1.0)
        return envelope * (0.55 + 0.45 * cycle)

    return traj


def _reset_ramp(peak: float, resets: int) -> Trajectory:
    """Linear rise that drops back to zero at regular intervals.

    Models tool wear: current climbs as the edge dulls, then returns to
    baseline when the tool is changed. The *envelope* still trends upward
    because each new tool starts slightly worse than the last.
    """

    def traj(progress: np.ndarray, _rng: np.random.Generator) -> np.ndarray:
        within = np.mod(progress * resets, 1.0)  # 0..1 through each tool's life
        drift = 0.25 * peak * progress  # each new tool starts slightly worse
        return peak * within + drift

    return traj


def _spiky(amplitude: float, rate_at_end: float) -> Trajectory:
    """Intermittent spikes whose frequency grows with progress."""

    def traj(progress: np.ndarray, rng: np.random.Generator) -> np.ndarray:
        probability = rate_at_end * progress
        hits = rng.random(progress.shape) < probability
        magnitude = rng.uniform(0.5, 1.0, size=progress.shape) * amplitude
        return np.where(hits, magnitude, 0.0)

    return traj


def _instability(amplitude: float) -> Trajectory:
    """Growing oscillation around the setpoint -- loss of speed regulation."""

    def traj(progress: np.ndarray, rng: np.random.Generator) -> np.ndarray:
        return amplitude * progress * rng.standard_normal(progress.shape)

    return traj


def _step(magnitude: float, at: float = 0.92) -> Trajectory:
    def traj(progress: np.ndarray, _rng: np.random.Generator) -> np.ndarray:
        return np.where(progress >= at, magnitude, 0.0)

    return traj


@dataclass(frozen=True)
class Scenario:
    """A named degradation pattern.

    `couples` scales how strongly the driving sensor's deviation bleeds into
    others, as a fraction of that deviation expressed in the target sensor's
    own units.
    """

    name: str
    description: str
    leads_to_failure: bool
    trajectories: dict[SensorCode, Trajectory] = field(default_factory=dict)
    couples: dict[tuple[SensorCode, SensorCode], float] = field(default_factory=dict)

    def trajectory_for(self, code: SensorCode) -> Trajectory:
        return self.trajectories.get(code, _flat)


# --------------------------------------------------------------------------
# Scenario registry
# --------------------------------------------------------------------------

NORMAL = Scenario(
    name="normal",
    description="Healthy operation. Noise around the operating point, no trend.",
    leads_to_failure=False,
)

BEARING_DEGRADATION = Scenario(
    name="bearing_degradation",
    description="Spindle bearing wear. Vibration rises slowly then accelerates; "
    "friction raises temperature and current draw.",
    leads_to_failure=True,
    trajectories={SensorCode.VIBRATION_RMS: _exponential_rise(peak=4.2, sharpness=4.0)},
    couples={
        (SensorCode.VIBRATION_RMS, SensorCode.TEMPERATURE): 3.1,
        (SensorCode.VIBRATION_RMS, SensorCode.SPINDLE_CURRENT): 1.4,
    },
)

OVERHEATING = Scenario(
    name="overheating",
    description="Coolant system losing effectiveness. Temperature ramps with a "
    "sawtooth cooling cycle; thermal load raises current.",
    leads_to_failure=True,
    trajectories={SensorCode.TEMPERATURE: _sawtooth_rise(peak=34.0, cycles=6)},
    couples={
        (SensorCode.TEMPERATURE, SensorCode.SPINDLE_CURRENT): 0.18,
        (SensorCode.TEMPERATURE, SensorCode.VIBRATION_RMS): 0.02,
    },
)

MOTOR_FAULT = Scenario(
    name="motor_fault",
    description="Electrical fault in the spindle motor. Intermittent current "
    "spikes with growing frequency and loss of speed regulation.",
    leads_to_failure=True,
    trajectories={
        SensorCode.SPINDLE_CURRENT: _spiky(amplitude=22.0, rate_at_end=0.35),
        SensorCode.RPM: _instability(amplitude=260.0),
    },
    couples={(SensorCode.SPINDLE_CURRENT, SensorCode.TEMPERATURE): 0.22},
)

TOOL_WEAR = Scenario(
    name="tool_wear",
    description="Cutting tool dulling. Current climbs as the edge wears and "
    "drops back at each tool change, with a slow upward envelope.",
    leads_to_failure=False,
    trajectories={SensorCode.SPINDLE_CURRENT: _reset_ramp(peak=7.5, resets=5)},
    couples={(SensorCode.SPINDLE_CURRENT, SensorCode.VIBRATION_RMS): 0.07},
)

SUDDEN_FAILURE = Scenario(
    name="sudden_failure",
    description="Abrupt mechanical failure. Normal until a step change near the "
    "end -- the case predictive maintenance cannot catch, included deliberately.",
    leads_to_failure=True,
    trajectories={
        SensorCode.VIBRATION_RMS: _step(magnitude=9.0),
        SensorCode.TEMPERATURE: _step(magnitude=18.0),
    },
)


SCENARIOS: dict[str, Scenario] = {
    s.name: s
    for s in (NORMAL, BEARING_DEGRADATION, OVERHEATING, MOTOR_FAULT, TOOL_WEAR, SUDDEN_FAILURE)
}


def get_scenario(name: str) -> Scenario:
    try:
        return SCENARIOS[name]
    except KeyError:
        available = ", ".join(sorted(SCENARIOS))
        raise ValueError(f"Unknown scenario {name!r}. Available: {available}") from None
