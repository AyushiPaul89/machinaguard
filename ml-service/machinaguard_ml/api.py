"""HTTP surface.

Trusts the backend, not the internet. This service is never exposed publicly:
it sits on the internal network, authenticates callers with a shared key, and
has no concept of users or tenants. Putting tenant checks here as well would
duplicate the backend's authorisation in a second place that could disagree
with it -- the backend is the only thing that decides who may see a machine,
and by the time a request arrives here it has already decided.
"""

from __future__ import annotations

import logging
import os
from datetime import UTC, datetime
from pathlib import Path

import numpy as np
from fastapi import Depends, FastAPI, Header, HTTPException, Request, status
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse

from .anomaly import AnomalyModel, InsufficientTrainingData
from .features import SensorWindow, build_vector, feature_names
from .schemas import (
    ContributionResponse,
    ScoreRequest,
    ScoreResponse,
    SensorWindowPayload,
    TrainRequest,
    TrainResponse,
)
from .store import ModelStore

log = logging.getLogger(__name__)

MODEL_ROOT = Path(os.getenv("ML_MODEL_DIR", "models"))
INTERNAL_KEY = os.getenv("ML_INTERNAL_KEY", "dev-internal-key")

app = FastAPI(
    title="MachinaGuard ML",
    version="0.1.0",
    description="Anomaly detection. Internal service -- not publicly routable.",
)

store = ModelStore(MODEL_ROOT)


def require_internal_key(x_internal_key: str = Header(default="")) -> None:
    """Shared-key check.

    Not a substitute for network isolation, and not pretending to be: it stops
    a misconfigured ingress or a curious process on the same host, nothing
    more. The real control is that this port is not published.
    """
    if x_internal_key != INTERNAL_KEY:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED, detail="invalid internal key"
        )


def _to_windows(payloads: list[SensorWindowPayload]) -> list[SensorWindow]:
    return [
        SensorWindow(
            sensor_code=payload.sensor_code,
            values=tuple(payload.values),
            baseline_mean=payload.baseline_mean,
            baseline_std=payload.baseline_std,
        )
        for payload in payloads
    ]


@app.exception_handler(RequestValidationError)
def handle_validation_error(request: Request, exc: RequestValidationError) -> JSONResponse:
    """Render validation errors without echoing the value that caused them.

    FastAPI's default handler includes the offending input in the 422 body.
    When that input is NaN or infinity -- precisely the case the sensor window
    validator exists to reject -- the response itself cannot be serialised, so
    the client gets a 500 and the real reason is buried in a stack trace. The
    input is replaced with its repr, which is informative and always encodable.
    """
    errors = []
    for error in exc.errors():
        errors.append(
            {
                "loc": [str(part) for part in error.get("loc", ())],
                "type": str(error.get("type", "value_error")),
                "msg": str(error.get("msg", "invalid value")),
                # repr, because the input may be NaN or infinity -- the very
                # thing being rejected -- and ctx carries the raw exception
                # object. Neither is JSON-encodable, and letting either through
                # turns a 422 into a 500.
                "input": repr(error.get("input")),
            }
        )

    return JSONResponse(
        status_code=422,
        content={"detail": errors},
    )


@app.get("/health")
def health() -> dict[str, str]:
    """Unauthenticated on purpose so the container orchestrator can call it."""
    return {"status": "up", "version": app.version}


@app.post(
    "/api/v1/train",
    response_model=TrainResponse,
    dependencies=[Depends(require_internal_key)],
)
def train(request: TrainRequest) -> TrainResponse:
    sensor_codes = tuple(
        {payload.sensor_code for window in request.windows for payload in window}
    )
    if not sensor_codes:
        raise HTTPException(status_code=422, detail="no sensors in the training data")

    expected = feature_names(sensor_codes)
    rows = np.asarray(
        [build_vector(_to_windows(window), expected) for window in request.windows],
        dtype=np.float64,
    )

    try:
        model = AnomalyModel.fit(expected, rows)
    except InsufficientTrainingData as exc:
        # 422, not 500. Too little history is a normal state for a newly
        # registered machine, not a server fault, and the backend needs to tell
        # the difference so it can keep waiting rather than alerting an operator.
        raise HTTPException(status_code=422, detail=str(exc)) from exc

    version = datetime.now(UTC).strftime("%Y%m%d%H%M%S")
    store.save(request.machine_id, model, version)
    log.info(
        "Trained %s on %d windows, %d features",
        request.machine_id,
        model.training_windows,
        len(expected),
    )

    return TrainResponse(
        machine_id=request.machine_id,
        model_version=version,
        training_windows=model.training_windows,
        feature_names=list(expected),
    )


@app.post(
    "/api/v1/score",
    response_model=ScoreResponse,
    dependencies=[Depends(require_internal_key)],
)
def score(request: ScoreRequest) -> ScoreResponse:
    loaded = store.load(request.machine_id)
    if loaded is None:
        # 404 so the backend can distinguish "not trained yet" from "scored and
        # healthy". Returning a neutral score instead would make an untrained
        # machine indistinguishable from a healthy one on the dashboard, which
        # is the exact failure the schema's null-consistency constraint exists
        # to prevent.
        raise HTTPException(
            status_code=404, detail=f"no model for machine {request.machine_id}"
        )

    model, version = loaded
    row = build_vector(_to_windows(request.windows), model.feature_names)
    scored = model.score(row)

    return ScoreResponse(
        machine_id=request.machine_id,
        anomaly_score=round(scored.anomaly_score, 4),
        is_anomaly=scored.is_anomaly,
        model_version=version,
        contributions=[
            ContributionResponse(
                feature=contribution.feature,
                value=round(contribution.value, 4),
                training_mean=round(contribution.training_mean, 4),
                training_std=round(contribution.training_std, 4),
                deviation=round(contribution.deviation, 3),
            )
            # Only the drivers, not all forty features: a technician reads the
            # top few and the rest is noise on a phone screen.
            for contribution in scored.top_contributions(limit=5)
        ],
    )
