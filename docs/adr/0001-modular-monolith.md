# ADR-0001 — Use a modular monolith for the backend

- **Status:** Proposed — review and accept/reject in Phase 2
- **Date:** 2026-12-14
- **Deciders:** both team members
- **Supersedes:** —

## Context

The backend must handle authentication, multi-tenancy, machine registry, sensor ingestion, telemetry queries, ML orchestration, health scoring, alerting, maintenance workflow and an LLM assistant. That is nine reasonably distinct concerns.

The obvious reflex is microservices — it is what "industry-grade" is assumed to look like, and it is what most architecture blog posts describe. We need to decide deliberately rather than by reflex.

Constraints that actually apply to us:

- **Two developers**, roughly 12–15 hours per week each, for about 20 weeks.
- **One deployment host**, on a free tier.
- **No operational staff**, no on-call, no observability budget.
- The project must be **finishable**, and must be **explainable in an interview**.

## Decision

Build the backend as a **modular monolith**: a single deployable Spring Boot JAR, internally divided into modules (`tenancy`, `iam`, `asset`, `ingestion`, `telemetry`, `intelligence`, `alerting`, `maintenance`, `assistant`, `platform`) with enforced boundaries.

Boundary rules:

1. A module never imports another module's `repo/` or `domain/` internals. Cross-module calls go through the owning module's `service/` interface.
2. `common/` and `config/` depend on nothing; everything may depend on them.
3. Decoupled flows use **in-process Spring application events** (`ReadingsIngestedEvent`, `InferenceCompletedEvent`) rather than direct calls.
4. Every query touching tenant data filters by `organization_id`.

Rule 1 is enforced by a **test**, using `spring-modulith-starter-test`, not by convention.

## Consequences

**Positive**

- One build, one deploy, one log stream, one database transaction boundary. A bug is reproducible locally in one process.
- Cross-cutting changes (adding a field from ingestion through to the dashboard) happen in one commit and one PR.
- ACID transactions across what would otherwise be service boundaries — no sagas, no eventual-consistency reconciliation, no distributed-transaction discussion at all.
- Module boundaries are real and verified, so the architecture argument still holds: we can explain exactly where the seams are and what it would take to split one out.
- Spring events give the decoupling benefit of messaging with none of the infrastructure.

**Negative**

- The whole application scales as one unit. At our scale (≈360k rows/day, 50 machines) this is irrelevant, but it is a real limitation.
- Boundary discipline depends on review and the Modulith test. Without them the modules would erode into a ball of mud — which is the actual failure mode of this pattern.
- A module cannot be deployed independently. We do not need this.

**Neutral**

- Splitting a module into a service later is genuinely feasible *because* the boundaries exist. That is the point of the pattern.

## Alternatives considered

### Microservices (rejected)

Nine services, each with its own deployment, network hop, failure mode, and partial-failure semantics. For two students this means spending the project on service discovery, distributed tracing, retry logic and data consistency rather than on the product. The scale that justifies microservices — independent team ownership and independent scaling — does not exist here.

> We judged that a correctly-reasoned monolith interviews **better** than a misconfigured microservice architecture. "We have one host and two engineers, so we built a modular monolith and enforced the boundaries with a test" is a stronger answer than an unexplained service mesh.

### Layered monolith — `controller/`, `service/`, `repository/` at the top level (rejected)

The conventional tutorial structure. Rejected because it scales badly in comprehension: every feature is smeared across three top-level packages, so no directory tells you what the system *does*. Package-by-feature keeps related code together and makes the boundaries visible in the tree.

### Separate ML service (accepted, but separately)

The ML service **is** split out, for a reason unrelated to this decision. See [ADR-0002](0002-separate-ml-service.md).

## Revisit if

- A single module needs to scale independently of the rest (sustained ingestion load would be the first candidate).
- The team grows past roughly four developers who need independent deploy cadence.
- Build or test time becomes an obstacle to iteration.
