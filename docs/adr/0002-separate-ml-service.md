# ADR-0002 — Run the ML workload as a separate Python service

- **Status:** Proposed — review and accept/reject in Phase 2
- **Date:** 2026-12-14
- **Deciders:** both team members
- **Related:** [ADR-0001](0001-modular-monolith.md)

## Context

[ADR-0001](0001-modular-monolith.md) argues for a single deployable backend. This ADR carves out one exception, so it needs a reason that does not also justify splitting everything else — otherwise it quietly undermines ADR-0001.

The ML workload requires Isolation Forest, XGBoost, SHAP, pandas rolling-window feature engineering, and scikit-learn preprocessing pipelines. These exist in Python. The JVM alternatives (Smile, Tribuo, DJL, Weka) exist but have thinner documentation, far smaller communities, no real SHAP equivalent, and would make every tutorial, Stack Overflow answer and paper implementation a translation exercise.

## Decision

Run ML inference and training in a **separate Python 3.12 FastAPI service**, called synchronously over HTTP from the Spring backend.

The split is justified by **exactly one thing: the language boundary.** We state this plainly rather than dressing it up as a scalability or bounded-context argument, because it is not one.

Design constraints that keep this from becoming a distributed-systems problem:

1. **The ML service is stateless.** It owns no database. Spring sends features, ML returns numbers. One system of record, always.
2. **Synchronous REST**, 3-second timeout, one retry, plus circuit-breaker-lite (skip calls for 60 s after five consecutive failures).
3. **Graceful degradation is mandatory.** If the ML service is unreachable the API still returns machine data with `healthScore: null` and an explicit reason — never a 500. Tested.
4. **Not publicly exposed.** Bound to the internal network, authenticated with a shared secret in `X-Internal-Key`.
5. **`FEATURE_ORDER` is a frozen contract** between training and inference. Changing it requires a new model version.

## Consequences

**Positive**

- Full access to the Python scientific ecosystem, which is the entire reason.
- Models can be retrained and redeployed without touching the backend.
- Statelessness makes the service trivially restartable and testable in isolation.
- Gives one honest, defensible instance of a service boundary — including the failure handling that a boundary demands. This is a better interview topic than nine boundaries we could not justify.

**Negative**

- A second language, runtime, dependency manager and container in the project. Real cost, accepted knowingly.
- A network hop on the scoring path, with latency and failure modes that must be handled (constraint 3).
- Two CI pipelines.
- Feature-engineering logic exists on both sides of the boundary — Spring aggregates windows in SQL, Python computes derived features. This duplication is the main risk, mitigated by the parity test required in Phase 10.

**Neutral**

- Deployment is two containers rather than one. Compose handles this without ceremony.

## Alternatives considered

### Java ML libraries, keeping one service (rejected)

Technically possible. Rejected because SHAP has no mature JVM equivalent, and explainability is the product's differentiator. Choosing a stack that makes the differentiating feature hard is the wrong trade, and we would also lose the ability to follow mainstream ML documentation directly.

### Python shelling out from Java, or JPype/GraalPy embedding (rejected)

Avoids the network hop but introduces process management, serialisation and version-coupling problems inside one deployable, and makes the ML code untestable on its own. All of the cost of a boundary with none of the benefit.

### Asynchronous messaging between Spring and ML (rejected for MVP)

A queue would decouple the services properly. Rejected because scoring runs on a 5-minute schedule with one producer and one consumer — a queue solves a throughput and backpressure problem we do not have. Synchronous REST with a timeout and a fallback is sufficient and far simpler. Revisit if scoring ever needs to keep up with sub-minute ingestion.

### Precompute everything in Postgres, no ML service (rejected)

Threshold and trend rules can be expressed in SQL, and we do build a 3-sigma baseline that way for comparison. But it cannot do multivariate anomaly detection or produce per-prediction attributions, which is most of the product's value.

## Revisit if

- Scoring must become near-synchronous with ingestion → introduce a queue.
- The parity between Spring-side and Python-side feature computation proves too hard to maintain → move all feature computation into Python.
- A JVM SHAP equivalent matures enough to remove the original justification.
