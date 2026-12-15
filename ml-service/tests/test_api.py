"""HTTP contract tests."""

from __future__ import annotations

import numpy as np
import pytest
from fastapi.testclient import TestClient

from machinaguard_ml import api
from machinaguard_ml.store import ModelStore

KEY = {"X-Internal-Key": "dev-internal-key"}


@pytest.fixture
def client(tmp_path, monkeypatch):
    """A client whose models go to a temporary directory.

    Without this the tests would write into the working tree and a later run
    would load a model a previous run fitted, so a passing suite could depend
    on state from an earlier one.
    """
    monkeypatch.setattr(api, "store", ModelStore(tmp_path))
    return TestClient(api.app)


def _window(rng, vibration_mean=2.0):
    return [
        {
            "sensorCode": "VIBRATION_RMS",
            "values": list(rng.normal(vibration_mean, 0.08, 12)),
            "baselineMean": 2.0,
            "baselineStd": 0.08,
        }
    ]


def _training_payload(machine_id="m-1", count=600):
    rng = np.random.default_rng(11)
    return {"machineId": machine_id, "windows": [_window(rng) for _ in range(count)]}


def test_health_needs_no_key():
    """The orchestrator's health probe cannot carry application credentials."""
    assert TestClient(api.app).get("/health").status_code == 200


def test_score_requires_the_internal_key(client):
    response = client.post(
        "/api/v1/score",
        json={"machineId": "m-1", "windows": _window(np.random.default_rng(1))},
    )
    assert response.status_code == 401


def test_scoring_an_untrained_machine_is_404_not_a_neutral_score(client):
    """"Not trained yet" and "healthy" must not look the same.

    Returning a neutral score for an untrained machine would show a machine
    nobody is monitoring as green on the dashboard -- the exact failure the
    schema's null-consistency constraint exists to prevent.
    """
    response = client.post(
        "/api/v1/score",
        headers=KEY,
        json={"machineId": "never-trained", "windows": _window(np.random.default_rng(2))},
    )
    assert response.status_code == 404


def test_train_then_score(client):
    trained = client.post("/api/v1/train", headers=KEY, json=_training_payload())
    assert trained.status_code == 200, trained.text
    body = trained.json()
    assert body["trainingWindows"] == 600
    assert len(body["featureNames"]) == 8

    rng = np.random.default_rng(42)
    scored = client.post(
        "/api/v1/score",
        headers=KEY,
        json={"machineId": "m-1", "windows": _window(rng, vibration_mean=5.2)},
    )
    assert scored.status_code == 200, scored.text
    payload = scored.json()
    assert payload["isAnomaly"] is True
    assert payload["modelVersion"] == body["modelVersion"]
    assert payload["contributions"], "an anomaly with no explanation is not actionable"
    assert payload["contributions"][0]["feature"].startswith("vibration_rms")


def test_too_little_training_data_is_422_not_500(client):
    """A new machine with little history is a normal state, not a server fault.

    The backend needs to tell the difference so it keeps waiting for data
    instead of paging someone.
    """
    response = client.post("/api/v1/train", headers=KEY, json=_training_payload(count=20))
    assert response.status_code == 422
    assert "below the" in response.json()["detail"]


def test_non_finite_values_are_rejected(client):
    """One NaN would make the score NaN, which compares false against every
    threshold -- so the machine would silently stop being evaluated.

    Posted as a raw body with a literal NaN token rather than through json=,
    because Python's encoder refuses to serialise NaN at all. That is how the
    value actually arrives: NaN is not valid JSON, but plenty of producers emit
    the bare token anyway and Python's parser accepts it, so the validator is
    the thing standing between that and a silently unevaluated machine.
    """
    response = client.post(
        "/api/v1/score",
        headers={**KEY, "Content-Type": "application/json"},
        content='{"machineId":"m-1","windows":[{"sensorCode":"VIBRATION_RMS","values":[1.0,NaN]}]}',
    )
    assert response.status_code == 422, response.text
