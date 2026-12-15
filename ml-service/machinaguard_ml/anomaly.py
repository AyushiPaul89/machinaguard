"""Unsupervised anomaly detection with an Isolation Forest.

Why unsupervised. Supervised failure prediction needs labelled failures, and a
factory that has just installed this system has none -- the labels only start
accumulating once technicians begin recording outcomes. Isolation Forest needs
no labels: it learns what this machine's normal looks like and reports how far
a window departs from it. The supervised model becomes possible later, once
maintenance_records.prediction_verdict has accumulated enough confirmed cases,
and that is a deliberate ordering rather than an omission.

Why per machine. Two identical CNC mills run at different baselines depending
on ambient temperature, foundation stiffness and how long since the last
service. A fleet-wide model spends its capacity learning which machine is which
instead of learning what degradation looks like.

Explainability without SHAP. The score alone is useless to a technician: "0.82"
tells them nothing actionable. Each feature's standardised deviation from the
training distribution is recorded alongside the score and ranked, so the output
says which sensors drove it -- "vibration_rms is 4.1 standard deviations above
this machine's normal". That is a real explanation of a real quantity, derived
from the same training data the model saw, and it costs one array operation
rather than a SHAP dependency.
"""

from __future__ import annotations

from dataclasses import dataclass, field

import numpy as np
from sklearn.ensemble import IsolationForest

#: Below this many windows the model is not trustworthy and training refuses.
#: At 5-minute windows this is a little over two days of data. Fitting on less
#: produces a model that calls everything normal, which is worse than no model
#: because it looks like it is working.
MIN_TRAINING_WINDOWS = 576

#: Expected share of training data that is genuinely abnormal. Real factory
#: history is not pure: some of it was recorded while a machine was already
#: degrading. Assuming perfectly clean data makes the boundary too tight.
DEFAULT_CONTAMINATION = 0.02


@dataclass(frozen=True)
class FeatureContribution:
    """How far one feature sits from this machine's learned normal."""

    feature: str
    value: float
    training_mean: float
    training_std: float
    deviation: float

    def as_dict(self) -> dict[str, float | str]:
        return {
            "feature": self.feature,
            "value": round(self.value, 4),
            "trainingMean": round(self.training_mean, 4),
            "trainingStd": round(self.training_std, 4),
            "deviation": round(self.deviation, 3),
        }


@dataclass(frozen=True)
class ScoredWindow:
    """One scored feature row."""

    anomaly_score: float
    is_anomaly: bool
    contributions: tuple[FeatureContribution, ...] = field(default=())

    def top_contributions(self, limit: int = 3) -> tuple[FeatureContribution, ...]:
        ranked = sorted(self.contributions, key=lambda c: abs(c.deviation), reverse=True)
        return tuple(ranked[:limit])


class InsufficientTrainingData(ValueError):
    """Raised rather than fitting a model that would be quietly useless."""


class AnomalyModel:
    """A fitted Isolation Forest plus the statistics needed to explain it."""

    def __init__(
        self,
        feature_names: tuple[str, ...],
        forest: IsolationForest,
        training_mean: np.ndarray,
        training_std: np.ndarray,
        training_windows: int,
    ) -> None:
        self.feature_names = feature_names
        self._forest = forest
        self._training_mean = training_mean
        self._training_std = training_std
        self.training_windows = training_windows

    @classmethod
    def fit(
        cls,
        feature_names: tuple[str, ...],
        rows: np.ndarray,
        contamination: float = DEFAULT_CONTAMINATION,
        random_state: int = 42,
    ) -> AnomalyModel:
        if rows.ndim != 2:
            raise ValueError(f"expected a 2-D array of rows, got shape {rows.shape}")
        if rows.shape[1] != len(feature_names):
            raise ValueError(
                f"{rows.shape[1]} columns for {len(feature_names)} feature names"
            )
        if rows.shape[0] < MIN_TRAINING_WINDOWS:
            raise InsufficientTrainingData(
                f"{rows.shape[0]} windows is below the {MIN_TRAINING_WINDOWS} minimum; "
                "a model fitted on this little data reports everything as normal"
            )

        forest = IsolationForest(
            n_estimators=200,
            contamination=contamination,
            # Fixed so that two runs on the same data give the same model.
            # Without it a retrain silently shifts every machine's score and
            # nobody can tell whether the machine changed or the model did.
            random_state=random_state,
            n_jobs=-1,
        )
        forest.fit(rows)

        training_std = rows.std(axis=0, ddof=0)
        return cls(
            feature_names=feature_names,
            forest=forest,
            training_mean=rows.mean(axis=0),
            training_std=training_std,
            training_windows=int(rows.shape[0]),
        )

    def score(self, row: tuple[float, ...] | np.ndarray) -> ScoredWindow:
        """Score one window, with per-feature attribution."""
        values = np.asarray(row, dtype=np.float64).reshape(1, -1)
        if values.shape[1] != len(self.feature_names):
            raise ValueError(
                f"{values.shape[1]} features supplied, model expects "
                f"{len(self.feature_names)}"
            )

        # decision_function is positive for inliers and negative for outliers.
        # Mapped to 0..1 ascending in abnormality so that a larger number means
        # a worse machine, which is the only direction a dashboard can show
        # without a legend explaining that lower is worse.
        raw = float(self._forest.decision_function(values)[0])
        anomaly_score = float(np.clip(0.5 - raw, 0.0, 1.0))
        is_anomaly = bool(self._forest.predict(values)[0] == -1)

        contributions = tuple(
            FeatureContribution(
                feature=name,
                value=float(values[0, index]),
                training_mean=float(self._training_mean[index]),
                training_std=float(self._training_std[index]),
                deviation=self._deviation(values[0, index], index),
            )
            for index, name in enumerate(self.feature_names)
        )

        return ScoredWindow(
            anomaly_score=anomaly_score,
            is_anomaly=is_anomaly,
            contributions=contributions,
        )

    def _deviation(self, value: float, index: int) -> float:
        """Standard deviations from the training mean for one feature.

        A zero training standard deviation means the feature never varied while
        the model was learning, so any departure is unbounded rather than
        infinite-valued; reporting 0.0 keeps the arithmetic finite and the
        feature simply never ranks, which is correct -- a constant feature
        carries no information about this window.
        """
        std = float(self._training_std[index])
        if std <= 0.0:
            return 0.0
        return float((value - self._training_mean[index]) / std)
