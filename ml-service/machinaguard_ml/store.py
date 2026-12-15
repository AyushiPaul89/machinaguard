"""Where fitted models live.

Models are written to disk as joblib files, one per machine, with a metadata
sidecar recording the feature order they were trained on. The sidecar is the
point: loading a model and scoring it against a differently-ordered feature
vector produces confident nonsense rather than an error, so the order is
checked on every load.

Model binaries are never committed. They are build artifacts derived from
customer data, they are large, and a stale one in the repository will
eventually get deployed by accident.
"""

from __future__ import annotations

import json
from pathlib import Path

import joblib

from .anomaly import AnomalyModel


class ModelMismatch(RuntimeError):
    """A stored model does not match the features it is being asked to score."""


class ModelStore:
    def __init__(self, root: Path) -> None:
        self._root = root
        self._root.mkdir(parents=True, exist_ok=True)

    def _paths(self, machine_id: str) -> tuple[Path, Path]:
        safe = machine_id.replace("/", "_").replace("\\", "_")
        return self._root / f"{safe}.joblib", self._root / f"{safe}.json"

    def save(self, machine_id: str, model: AnomalyModel, version: str) -> None:
        model_path, meta_path = self._paths(machine_id)
        joblib.dump(model, model_path)
        meta_path.write_text(
            json.dumps(
                {
                    "machineId": machine_id,
                    "modelVersion": version,
                    "featureNames": list(model.feature_names),
                    "trainingWindows": model.training_windows,
                },
                indent=2,
            ),
            encoding="utf-8",
        )

    def load(self, machine_id: str) -> tuple[AnomalyModel, str] | None:
        model_path, meta_path = self._paths(machine_id)
        if not model_path.exists() or not meta_path.exists():
            return None

        metadata = json.loads(meta_path.read_text(encoding="utf-8"))
        model: AnomalyModel = joblib.load(model_path)

        # The check that makes the sidecar worth keeping. Adding a sensor to a
        # machine changes the feature vector; scoring the old model against the
        # new vector would line features up against the wrong columns and
        # return a plausible number computed from the wrong data.
        stored = tuple(metadata.get("featureNames", ()))
        if stored != model.feature_names:
            raise ModelMismatch(
                f"{machine_id}: metadata lists {len(stored)} features, "
                f"model has {len(model.feature_names)}"
            )

        return model, str(metadata["modelVersion"])

    def exists(self, machine_id: str) -> bool:
        model_path, meta_path = self._paths(machine_id)
        return model_path.exists() and meta_path.exists()
