"""Request and response shapes.

These are the contract between the Spring Boot backend and this service. They
are deliberately explicit: the backend generates nothing from them, so a
mismatch surfaces as a validation error naming the field rather than a null
appearing three layers away.
"""

from __future__ import annotations

from pydantic import BaseModel, Field, field_validator


class SensorWindowPayload(BaseModel):
    """Readings for one sensor over one window, oldest first."""

    sensor_code: str = Field(alias="sensorCode", min_length=1, max_length=40)
    values: list[float] = Field(min_length=1)
    baseline_mean: float | None = Field(default=None, alias="baselineMean")
    baseline_std: float | None = Field(default=None, alias="baselineStd")

    model_config = {"populate_by_name": True}

    @field_validator("values")
    @classmethod
    def reject_non_finite(cls, values: list[float]) -> list[float]:
        """NaN and infinity poison every downstream statistic silently.

        A single NaN makes the window mean NaN, which makes the anomaly score
        NaN, which compares false against every threshold -- so the machine
        stops being flagged rather than erroring. Rejecting at the boundary
        turns a silent blind spot into a 422 that names the sensor.
        """
        for value in values:
            if value != value or value in (float("inf"), float("-inf")):
                raise ValueError("values must be finite")
        return values


class ScoreRequest(BaseModel):
    machine_id: str = Field(alias="machineId")
    windows: list[SensorWindowPayload] = Field(min_length=1)

    model_config = {"populate_by_name": True}


class ContributionResponse(BaseModel):
    feature: str
    value: float
    training_mean: float = Field(serialization_alias="trainingMean")
    training_std: float = Field(serialization_alias="trainingStd")
    deviation: float

    model_config = {"populate_by_name": True}


class ScoreResponse(BaseModel):
    machine_id: str = Field(serialization_alias="machineId")
    anomaly_score: float = Field(serialization_alias="anomalyScore")
    is_anomaly: bool = Field(serialization_alias="isAnomaly")
    model_version: str = Field(serialization_alias="modelVersion")
    contributions: list[ContributionResponse]

    model_config = {"populate_by_name": True}


class TrainRequest(BaseModel):
    machine_id: str = Field(alias="machineId")
    #: Each entry is one window: a list of per-sensor windows.
    windows: list[list[SensorWindowPayload]] = Field(min_length=1)

    model_config = {"populate_by_name": True}


class TrainResponse(BaseModel):
    machine_id: str = Field(serialization_alias="machineId")
    model_version: str = Field(serialization_alias="modelVersion")
    training_windows: int = Field(serialization_alias="trainingWindows")
    feature_names: list[str] = Field(serialization_alias="featureNames")

    model_config = {"populate_by_name": True}
