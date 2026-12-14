# MachinaGuard

> **Predict problems. Prevent downtime.**

An AI/ML-powered predictive-maintenance and machine-health monitoring platform for small and medium-sized manufacturing companies, built around CNC machines.

**Status:** in development. Schema, simulator and backend foundation are in place; authentication, ingestion, the dashboard and the ML service are next. See [docs/ROADMAP.md](docs/ROADMAP.md).

---

## The problem

Manufacturing SMEs depend on CNC machines, motors, pumps and compressors. When one fails unexpectedly, the cost is production downtime, missed deliveries, emergency repair premiums and wasted material.

Most smaller plants still run on periodic manual inspection, spreadsheets, paper maintenance logs and technician experience. These systems are **reactive** — they tell you a machine has failed, not that it is about to.

Factories already have the machine data and the maintenance history. What they lack is an accessible software system that turns that data into maintenance decisions.

## What MachinaGuard does

MachinaGuard is not "an ML model that predicts machine failure." It is a complete product built around that model:

```
DATA  →  INTELLIGENCE  →  EXPLANATION  →  DECISION  →  ACTION  →  OUTCOME
```

Sensor readings are ingested, scored for anomalies, converted into a health score and failure risk, explained in terms a technician can act on, raised as a deduplicated alert, turned into a work order, and finally closed with a recorded outcome — including whether the prediction was actually correct. That last step feeds back into the model's measured precision.

## Planned features

- Multi-tenant organisation and factory management with 4-role RBAC
- Machine registration with per-machine sensor configuration and thresholds
- Sensor ingestion via CSV upload and JSON API, with per-row validation
- Fleet health dashboard and sensor trend visualisation
- Unsupervised anomaly detection (Isolation Forest) with per-machine baselines
- Transparent 0–100 machine health score with a full component breakdown
- Supervised failure-risk prediction with honest, time-split evaluation
- Per-prediction explanations via SHAP and deviation attribution
- Alert lifecycle with deduplication and auto-resolution
- Maintenance work orders with outcome and prediction-verdict capture
- Grounded LLM assistant that explains ML output without inventing data
- Configurable machine-degradation simulator for demos and training data

## Architecture

```
React + TypeScript  ──►  Spring Boot (modular monolith)  ──►  PostgreSQL
                                     │
                                     └──►  Python / FastAPI ML service
```

A modular monolith, not microservices: one deployable backend with enforced internal module boundaries. The ML service is split out for exactly one reason — the scientific Python ecosystem has no JVM equivalent.

Full detail, including the database schema, REST API design, ML pipeline and LLM guardrails, is in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Tech stack

| Layer | Technology | Why |
|---|---|---|
| Frontend | React 19, TypeScript, Vite, Tailwind, Recharts | Types generated from the backend's OpenAPI spec, so the API contract can't silently drift |
| Server state | TanStack Query | Caching, refetch and polling without hand-rolled `useEffect` data fetching |
| Backend | Java 21, Spring Boot 3.5, Spring Security, Spring Data JPA | Mature B2B stack; method-level security and a well-understood persistence layer |
| Database | PostgreSQL 16 | ACID for the business domain plus JSONB for evolving sensor and explanation payloads — one database, not two |
| Migrations | Flyway | Versioned, reviewable schema. `ddl-auto` is never used |
| ML | Python 3.12, FastAPI, pandas, scikit-learn, XGBoost, SHAP | The only ecosystem with these models and explainers |
| Testing | JUnit 5, Testcontainers, pytest, Vitest, Playwright | Integration tests run against a real Postgres, not H2 |
| Infra | Docker Compose, GitHub Actions | One host, two engineers — Compose is the right scale |

Each choice, including the ones deliberately rejected (Kafka, Kubernetes, Redis, MQTT, TimescaleDB), is justified in [ARCHITECTURE.md §0](docs/ARCHITECTURE.md).

## Repository layout

```
backend/      Spring Boot modular monolith
frontend/     React + TypeScript + Vite
ml-service/   FastAPI anomaly detection and risk prediction
simulator/    Machine degradation data generator
infra/        Docker Compose, reverse proxy, seed data
docs/         Roadmap, architecture, ADRs, schema, model card
scripts/      Development and demo helper scripts
```

## Getting started

Prerequisites: JDK 21, Node 22, Python 3.12, Docker Desktop.

```bash
git clone https://github.com/<user>/machinaguard.git
cd machinaguard
cp .env.example .env     # then fill in local values

docker compose -f infra/docker-compose.dev.yml up -d   # Postgres
```

Full setup instructions will live in `docs/SETUP.md` as each service lands.

## Documentation

| Document | Contents |
|---|---|
| [docs/ROADMAP.md](docs/ROADMAP.md) | 26 development phases, work division, testing and commit plan per phase |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Technology decisions, folder structures, ER design, REST/ML/LLM architecture, deployment |
| `docs/adr/` | Architecture Decision Records |

## Licence

[MIT](LICENSE)
