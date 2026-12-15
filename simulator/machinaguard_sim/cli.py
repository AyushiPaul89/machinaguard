"""Command line for the simulator.

Two commands, matching the two ways a demo needs data.

`csv` writes a file, for showing the upload path and for seeding a database
before a demo so the dashboard has history to draw.

`push` sends readings to a running backend, for showing a machine degrade while
somebody watches. The credentials come from the environment rather than flags
so they do not end up in a shell history that gets screen-shared.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import urllib.error
import urllib.request
from pathlib import Path

from .generator import backfill
from .scenarios import SCENARIOS, get_scenario
from .sink import HttpSink, write_csv


def _login(base_url: str, email: str, password: str) -> str:
    payload = json.dumps({"email": email, "password": password}).encode("utf-8")
    request = urllib.request.Request(
        f"{base_url.rstrip('/')}/api/v1/auth/login",
        data=payload,
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    try:
        with urllib.request.urlopen(request, timeout=15) as response:
            return str(json.loads(response.read().decode("utf-8"))["accessToken"])
    except urllib.error.HTTPError as error:
        raise SystemExit(
            f"login failed with HTTP {error.code}. Check MG_EMAIL and MG_PASSWORD."
        ) from error


def _build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        prog="machinaguard-sim",
        description="Generate realistic CNC sensor data for demos and development.",
    )
    subparsers = parser.add_subparsers(dest="command", required=True)

    for name in ("csv", "push"):
        sub = subparsers.add_parser(
            name,
            help="write readings to a file" if name == "csv" else "post readings to the backend",
        )
        sub.add_argument("--machine-code", default="CNC-001", help="asset code to label rows with")
        sub.add_argument(
            "--scenario",
            default="normal",
            choices=sorted(SCENARIOS),
            help="which degradation pattern to generate",
        )
        sub.add_argument("--days", type=float, default=7.0, help="how much history to generate")
        sub.add_argument(
            "--interval", type=int, default=60, help="seconds between readings per sensor"
        )
        sub.add_argument("--seed", type=int, default=42, help="fixed so runs are reproducible")
        if name == "csv":
            sub.add_argument(
                "--out", type=Path, help="file to write; omit to write to standard output"
            )
        else:
            sub.add_argument(
                "--machine-id", required=True, help="the machine's UUID in the backend"
            )
            sub.add_argument("--base-url", default="http://localhost:8080")
            sub.add_argument("--batch-size", type=int, default=1_000)

    return parser


def main(argv: list[str] | None = None) -> int:
    args = _build_parser().parse_args(argv)

    generator = backfill(
        machine_code=args.machine_code,
        scenario=get_scenario(args.scenario),
        days=args.days,
        interval_seconds=args.interval,
        seed=args.seed,
    )

    if args.command == "csv":
        destination = args.out if args.out else sys.stdout
        written = write_csv(generator.generate(), destination)
        # To stderr, so that piping the CSV to another command still works.
        print(f"{written:,} readings written", file=sys.stderr)
        failure = generator.failure_at()
        if failure is not None:
            print(f"scenario reaches failure at {failure.isoformat()}", file=sys.stderr)
        return 0

    email = os.getenv("MG_EMAIL")
    password = os.getenv("MG_PASSWORD")
    if not email or not password:
        raise SystemExit(
            "Set MG_EMAIL and MG_PASSWORD. They are read from the environment rather "
            "than passed as flags so they do not land in a shared shell history."
        )

    token = _login(args.base_url, email, password)
    sink = HttpSink(args.base_url, token, args.machine_id)
    result = sink.send(generator.generate(), batch_size=args.batch_size)

    print(
        f"{result.accepted:,} accepted, {result.duplicates:,} duplicate, "
        f"{result.rejected:,} rejected across {result.batches} batches",
        file=sys.stderr,
    )
    # Duplicates are not an error: re-running the same seed and scenario
    # produces identical readings, and the unique constraint means the second
    # run is a no-op rather than a doubling.
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
