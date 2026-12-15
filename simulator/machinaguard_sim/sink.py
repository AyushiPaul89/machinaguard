"""Where generated readings go.

Two sinks. CSV writes a file in the format the upload endpoint parses, which is
what a demo uses to show the upload path working. HTTP pushes straight to the
ingestion API, which is what a live demo uses to show a machine degrading while
somebody watches the dashboard.

Both are batched. Posting one reading per request for a week of five-second
data would be 120,000 requests, and the ingestion endpoint accepts up to 10,000
readings at a time precisely so that it does not have to be.
"""

from __future__ import annotations

import json
import urllib.error
import urllib.request
from collections.abc import Iterable, Iterator
from dataclasses import dataclass
from datetime import UTC, datetime
from pathlib import Path
from typing import TextIO

from .generator import Reading

#: Matches the backend's @Size(max = 10_000) on the ingestion request.
MAX_BATCH = 10_000



def _iso_z(moment: datetime) -> str:
    """ISO-8601 ending in Z rather than +00:00.

    Both are valid ISO-8601 and Java's Instant.parse accepts either, but Z is
    what the API documents and what every example in the docs shows. Emitting
    the form the documentation promises means a file the simulator writes is
    also a file somebody can copy as a template.
    """
    return moment.astimezone(UTC).isoformat().replace("+00:00", "Z")


def _chunks(readings: Iterable[Reading], size: int) -> Iterator[list[Reading]]:
    batch: list[Reading] = []
    for reading in readings:
        batch.append(reading)
        if len(batch) >= size:
            yield batch
            batch = []
    if batch:
        yield batch


def write_csv(readings: Iterable[Reading], destination: Path | TextIO) -> int:
    """Write the upload format: timestamp, sensor_code, value, quality."""
    handle: TextIO
    should_close = False
    if isinstance(destination, Path):
        destination.parent.mkdir(parents=True, exist_ok=True)
        handle = destination.open("w", encoding="utf-8", newline="\n")
        should_close = True
    else:
        handle = destination

    written = 0
    try:
        handle.write("timestamp,sensor_code,value,quality\n")
        for reading in readings:
            # Built here rather than from Reading.as_csv_row, which also emits
            # machine_code. The upload endpoint identifies the machine from the
            # URL and rejects unknown columns' rows, so including it would make
            # every file the simulator writes unloadable -- and the header
            # would disagree with the rows, which is worse than either alone.
            handle.write(
                f"{_iso_z(reading.recorded_at)},{reading.sensor_code},"
                f"{reading.value:.4f},100\n"
            )
            written += 1
    finally:
        if should_close:
            handle.close()
    return written


@dataclass
class IngestionResult:
    accepted: int
    duplicates: int
    rejected: int
    batches: int


class HttpSink:
    """Posts readings to the backend's ingestion endpoint.

    Uses urllib rather than requests so the simulator has no dependency beyond
    numpy. It is a demo tool run from a terminal, not a service.
    """

    def __init__(self, base_url: str, token: str, machine_id: str, timeout: float = 30.0) -> None:
        self._base_url = base_url.rstrip("/")
        self._token = token
        self._machine_id = machine_id
        self._timeout = timeout

    def send(self, readings: Iterable[Reading], batch_size: int = 1_000) -> IngestionResult:
        if batch_size > MAX_BATCH:
            raise ValueError(f"batch_size above the API's {MAX_BATCH} limit")

        url = f"{self._base_url}/api/v1/machines/{self._machine_id}/readings"
        totals = IngestionResult(accepted=0, duplicates=0, rejected=0, batches=0)

        for batch in _chunks(readings, batch_size):
            payload = json.dumps(
                {
                    "readings": [
                        {
                            "sensorCode": reading.sensor_code,
                            "recordedAt": _iso_z(reading.recorded_at),
                            "value": round(reading.value, 4),
                        }
                        for reading in batch
                    ]
                }
            ).encode("utf-8")

            request = urllib.request.Request(
                url,
                data=payload,
                headers={
                    "Content-Type": "application/json",
                    "Authorization": f"Bearer {self._token}",
                },
                method="POST",
            )

            try:
                with urllib.request.urlopen(request, timeout=self._timeout) as response:
                    body = json.loads(response.read().decode("utf-8"))
            except urllib.error.HTTPError as error:
                detail = error.read().decode("utf-8", errors="replace")[:500]
                raise RuntimeError(
                    f"ingestion failed with HTTP {error.code}: {detail}"
                ) from error

            totals.accepted += int(body.get("acceptedRows", 0))
            totals.duplicates += int(body.get("duplicateRows", 0))
            totals.rejected += int(body.get("rejectedRows", 0))
            totals.batches += 1

        return totals
