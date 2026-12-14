# MachinaGuard — Product Requirements Document

> **Status:** v0.1 draft · Phase 0 · Last updated 2026-12-14
>
> This is a **draft to argue with**, not a settled answer. Sections marked ⚠️ **DECIDE TOGETHER** need a real conversation between both team members before they are treated as fixed.

---

## 1. Value proposition

> **MachinaGuard tells a small factory which machine is about to fail, why, and what to do about it — before it stops.**

If that needs a second sentence to explain, the scope has grown too large. Check it against this sentence whenever a new feature is proposed.

---

## 2. The problem

Small and medium manufacturers run their output on a handful of CNC machines. One unplanned spindle or bearing failure cascades: production stops, the order ships late, the repair is paid at emergency rates, and material in progress is scrapped.

These plants are not short of data. The machines emit temperature, vibration, current and spindle speed; the maintenance register records every past repair. What they lack is anything that converts that data into a decision. The existing tooling is:

| What they use today | Why it fails |
|---|---|
| Periodic manual inspection | Catches a fault only if it happens to be visible on inspection day |
| Spreadsheets and paper maintenance logs | Record history; never predict from it |
| Machine alarm panels | Fire when a threshold is already breached — the failure has begun |
| Technician experience | Real and valuable, but undocumented, unscalable, and it walks out the door when they do |

Every one of these is **reactive**. They report that a machine *has* failed, not that it is *going to*.

**The gap:** the data and the history both exist. The software layer that turns them into a maintenance decision does not.

### Why this is worth building

A threshold alarm sees a single value at a single instant. A vibration reading climbing 2.0 → 2.1 → 2.3 → 2.7 → 3.2 → 3.8 → 4.5 mm/s over six days never trips a point threshold until the last step — but the **trend** is unambiguous from day two. That gap between "detectable" and "alarming" is where MachinaGuard lives, and it is multiple days wide.

---

## 3. What MachinaGuard is

A multi-tenant web platform that runs a complete loop:

```
DATA  →  INTELLIGENCE  →  EXPLANATION  →  DECISION  →  ACTION  →  OUTCOME
                                                                    │
                            └───────────── LEARNING ◄───────────────┘
```

Concretely: sensor readings are ingested and validated → scored for anomalies against the machine's own learned baseline → combined into a 0–100 health score and a failure-risk probability → explained as specific contributing factors in plain language → raised as a deduplicated alert → converted into an assigned work order → closed with a recorded outcome, including **whether the prediction was actually right** → which feeds back as the system's measured precision.

**MachinaGuard is not an ML model with a web page attached.** The model is one component. The product is the loop.

---

## 4. Target users

**Primary customer:** small and medium manufacturing companies, 10–200 machines, running CNC machining, automotive components, metal fabrication, plastics, packaging, textiles or food processing.

**Initial machine focus:** CNC machines (mills and lathes). One machine class done properly beats seven done shallowly — the sensor semantics, failure modes and baselines differ per class, and getting one right proves the architecture generalises.

**Four user roles.** Full behavioural detail in [PERSONAS.md](PERSONAS.md); authorization rules in [PERMISSION_MATRIX.md](PERMISSION_MATRIX.md).

| Role | Core job | Primary screen |
|---|---|---|
| **System Administrator** | Set up the organisation, factories, users and machines | Admin pages |
| **Plant Manager** | Know whether production capacity is at risk, and what it is costing | Fleet dashboard |
| **Maintenance Manager** | Decide what gets worked on, in what order, by whom | Alerts + task board |
| **Maintenance Technician** | Inspect the machine, fix it, record what was actually found | Assigned task list |

---

## 5. Scope

### 5.1 In scope for MVP

| # | Capability | Why it earns its place |
|---|---|---|
| 1 | Organisation / factory / user management, 4-role RBAC | B2B software is multi-tenant by definition; tenant isolation is the credibility test |
| 2 | Machine registration with per-machine sensor configuration and thresholds | Not every machine has every sensor — this must be data, not schema |
| 3 | Sensor ingestion via CSV upload and JSON API, with per-row validation | Real factory exports are messy; partial success with a rejection report is correct behaviour |
| 4 | Fleet dashboard and sensor trend visualisation with threshold reference lines | The screen that opens every demo |
| 5 | Unsupervised anomaly detection against per-machine learned baselines | No labelled failure data exists at the start — unsupervised is the only honest option |
| 6 | Transparent 0–100 health score with full component breakdown | A score you cannot explain is a score nobody trusts |
| 7 | Alert generation with deduplication and auto-resolution | Without dedup you generate 288 identical alerts per machine per day |
| 8 | Maintenance work orders: create from alert, assign, execute, complete | Converts a prediction into an action — this is what makes it a product |
| 9 | Outcome recording including **prediction verdict** | Closes the loop and yields a real accuracy figure |
| 10 | Maintenance history and KPIs (MTTR, MTBF, downtime, cost) | What a plant manager actually asks for |

### 5.2 In scope if on schedule

| # | Capability | Cut if behind |
|---|---|---|
| 11 | Supervised failure-risk prediction with honest time-split evaluation | 4th to cut |
| 12 | Per-prediction explanations (SHAP / deviation attribution) | 3rd to cut |
| 13 | Grounded LLM assistant explaining ML output | 2nd to cut |
| 14 | Configurable degradation simulator (6 scenarios) | Keep — it is the demo engine |

### 5.3 Explicit non-goals

Not "later" — **not at all**, for this version. Each would be its own project.

- ERP / MES / SCADA integration
- Native mobile application
- Real IoT hardware, PLC drivers, MQTT, OPC-UA
- Billing, subscriptions, payments, multi-currency
- Internationalisation
- Email / SMS / Slack / push notifications — **in-app alerts only**
- SSO, OAuth providers, SAML, 2FA
- Computer-vision defect detection
- Energy consumption monitoring
- Spare-parts inventory and procurement
- Technician scheduling / shift optimisation
- Digital twin or physics simulation
- Remaining-useful-life (RUL) estimation in hours
- Automated model retraining pipelines

> When a "wouldn't it be cool if…" idea arrives: open a GitHub issue, label it `p3-postponed`, close the tab. It is captured, it is out of your head, and it is not eating the MVP. In an interview, a prioritised list of what you deliberately did not build is a *stronger* answer than a half-built version of any of it.

---

## 6. The golden demo path

⚠️ **DECIDE TOGETHER** — agree this exact sequence before writing any code. Every feature either serves this path or is secondary. Revisit it at the end of each phase.

The eight steps an interviewer will be shown:

1. **Log in** as Maintenance Manager → fleet dashboard, 15 machines, health at a glance, two in WARNING.
2. **Open CNC-004** (health 58, band WARNING) → trend chart shows vibration climbing over six days, crossing the warning reference line.
3. **Ask "why 58?"** → score breakdown shows exactly which components cost points.
4. **View the explanation** → "vibration RMS rising steadily, 140% above this machine's baseline; spindle temperature also elevated."
5. **Ask the assistant** "Why is CNC-004 at high risk?" → grounded answer citing only real values, with source chips.
6. **Create a work order from the alert** → assign to a technician. Provenance from prediction to action is preserved.
7. **Log in as the Technician** → complete the task, record findings, root cause, cost, downtime, and mark **"prediction was correct."**
8. **Back to the manager view** → alert auto-resolved, health recovering, and **model precision now reads 78%, computed from technician verdicts.**

Step 8 is the one that matters. It closes the loop and is what almost no student project can show.

### Success criterion

> A maintenance manager sees a degrading machine **24 hours or more before failure**, understands **why** from the explanation alone, and dispatches a technician — in **under 3 minutes**, start to finish.

---

## 7. Non-functional requirements

| Requirement | Target | Rationale |
|---|---|---|
| API latency (p95) | < 300 ms | Interactive feel on list and detail views |
| Dashboard first contentful paint | < 2 s | The first screen a reviewer sees |
| Sensor ingestion throughput | 50,000 rows < 30 s | A month of one machine's data in one upload |
| Trend query, any range | ≤ 500 points, < 500 ms | Server-side downsampling; the browser must never receive 120k points |
| Supported scale | 50 machines × 5 sensors × 1 reading/min ≈ **360k rows/day** | Realistic for a mid-size plant |
| Anomaly detection lead time | ≥ 24 h before simulated failure | Below this the product has no purpose |
| False alerts | ≤ 20 per week across 15 machines | Above this, users stop reading alerts — alert fatigue is a product failure |
| Availability | Best-effort free tier | Not a production SLA; be honest about this |
| Tenant isolation | **Zero** cross-tenant reads, proven by test | Non-negotiable; one integration test proves it |

---

## 8. Assumptions and risks

| # | Assumption | Risk if wrong | Mitigation |
|---|---|---|---|
| A1 | We will have **no real labelled failure data** | The supervised model cannot be honestly validated | Simulator for primary labels + the public **AI4I 2020** dataset for real-data validation. Declare synthetic data explicitly in the README and model card. |
| A2 | Simulated degradation resembles real degradation closely enough to be instructive | Models tuned on unrealistic data would not transfer | Correlate sensors physically; add shift patterns, noise and gaps. Validate against AI4I. State the limitation plainly. |
| A3 | ~12–15 focused hours per week each, for ~20 weeks | Scope does not fit | Phases ranked by priority with a documented cut order; two buffer weeks |
| A4 | Plain PostgreSQL handles the data volume | Slow queries | Composite index benchmarked in Phase 3; partitioning path documented |
| A5 | Free hosting tiers suffice for the demo | Cold starts hurt the live demo | Uptime pinger; local Docker fallback; recorded video backup |

### The honesty position

⚠️ **DECIDE TOGETHER — and then hold the line.**

We do not have a factory. Our failure labels are synthetic. The correct response is to **say so, prominently**, and show the validation we did anyway. An unexplained 0.98 accuracy invites exactly one question, and we would have no answer. "We trained on simulator data, validated the approach on a public real-world dataset, here are both sets of metrics, and here is what we would need before deploying on a real floor" is a stronger answer and an honest one.

---

## 9. Out-of-scope decisions recorded elsewhere

| Decision | Where |
|---|---|
| Modular monolith over microservices | [adr/0001-modular-monolith.md](adr/0001-modular-monolith.md) |
| Separate Python ML service | [adr/0002-separate-ml-service.md](adr/0002-separate-ml-service.md) |
| Long-format sensor storage | [adr/0003-long-format-sensor-storage.md](adr/0003-long-format-sensor-storage.md) |
| Full technology justification | [ARCHITECTURE.md §0](ARCHITECTURE.md) |
| Build order and effort estimates | [ROADMAP.md](ROADMAP.md) |

---

## 10. Open questions

Resolve these before Phase 3 (database design) closes.

| # | Question | Owner | Needed by |
|---|---|---|---|
| Q1 | Do we support more than one machine type in the MVP, or CNC only? | Both | Phase 3 |
| Q2 | Is the health-score band set 85/70/45 right, or should it be tuned after simulator data exists? | Both | Phase 12 |
| Q3 | Should Plant Manager be able to create work orders, or only request them? | Both | Phase 5 |
| Q4 | What failure-prediction horizon do we commit to — 24 h, 48 h, or configurable? | Both | Phase 13 |
| Q5 | Can we get 20 minutes with a real maintenance engineer? | Both | Phase 2 |

> **Q5 is worth more than it looks.** One conversation with someone who has actually run a factory floor will change this document more than a week of coding. It is also a sentence interviewers remember.
