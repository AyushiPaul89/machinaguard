# MachinaGuard — User Stories

> **Status:** v0.1 draft · Phase 0 · Terms defined in [GLOSSARY.md](GLOSSARY.md), roles in [PERSONAS.md](PERSONAS.md)
>
> MoSCoW-tagged. **Must** = the demo fails without it. **Should** = build if on schedule. **Could** = only after everything above is polished. **Won't** = recorded so it stops being re-proposed.
>
> IDs are stable. When these become GitHub issues, reference the story ID in the issue body so the trace from requirement to code survives.

---

## Legend

| Tag | Meaning | Count |
|---|---|---|
| 🔴 **MUST** | MVP-critical | 22 |
| 🟡 **SHOULD** | Build if on schedule | 9 |
| 🔵 **COULD** | Post-MVP | 6 |
| ⚫ **WON'T** | Explicitly rejected for this version | 7 |

---

## Epic A — Access & administration *(Phase 5)*

| ID | Story | Tag | Acceptance criteria |
|---|---|:--:|---|
| **A1** | As any user, I want to log in with email and password so I can reach my factory's data. | 🔴 | Valid credentials return an access token and set a refresh cookie. Invalid credentials return 401 with no indication of whether the email exists. |
| **A2** | As any user, I want my session to persist across page reloads so I am not logged out while working. | 🔴 | Expired access token triggers a silent refresh; the user notices nothing. A failed refresh redirects cleanly to login. |
| **A3** | As a System Administrator, I want to invite users and assign roles so the right people have the right access. | 🔴 | Admin can invite, list, re-role and disable. No public self-registration exists. |
| **A4** | As any user, I want to see only my own organisation's data so tenant data never leaks. | 🔴 | Any cross-organisation request returns **404**, not 403. Proven by integration test on every resource type. |
| **A5** | As a System Administrator, I want to create factories so machines can be grouped by site. | 🔴 | Factory has name, code, timezone. Code unique per organisation. |
| **A6** | As any user, I want the navigation to show only what my role can do so the UI is not full of dead ends. | 🔴 | Nav differs per role. Hiding is **UX only** — the backend independently enforces every rule. |
| **A7** | As a System Administrator, I want an audit log of auth and role changes so account changes are traceable. | 🟡 | Login, logout, role change and user disable are recorded with actor, timestamp and IP. |

## Epic B — Machines & configuration *(Phase 6)*

| ID | Story | Tag | Acceptance criteria |
|---|---|:--:|---|
| **B1** | As a Maintenance Manager, I want to register a machine with its identity and criticality so the system knows what it is monitoring. | 🔴 | Asset code unique per organisation; duplicate returns 409. |
| **B2** | As a Maintenance Manager, I want to configure which sensors a machine has so machines with different instrumentation are handled correctly. | 🔴 | Sensors enabled per machine. A reading for a non-configured sensor is rejected at ingestion. |
| **B3** | As a Maintenance Manager, I want to set warning and alarm thresholds per sensor so alerts match this machine's real operating range. | 🔴 | Validation rejects inverted ranges (`warn_high ≥ alarm_high`). Thresholds render as reference lines on the trend chart. |
| **B4** | As any user, I want to filter and search the machine list so I can find a machine in a fleet of 50. | 🔴 | Filters on factory, status, criticality, health band and free-text; combine correctly; pagination stable. |
| **B5** | As a Plant Manager, I want to set machine criticality so business importance is captured separately from engineering thresholds. | 🔴 | PM can change criticality but not thresholds. See [PERMISSION_MATRIX.md](PERMISSION_MATRIX.md) §3. |
| **B6** | As a Maintenance Manager, I want to decommission a machine rather than delete it so history is preserved. | 🟡 | Status becomes `DECOMMISSIONED`; blocked while open work orders exist; history remains readable. |
| **B7** | As a System Administrator, I want to bulk-import machines from CSV so setting up 50 machines is not 50 forms. | 🟡 | Same validation and rejection reporting as sensor ingestion. |

## Epic C — Data ingestion *(Phase 7)*

| ID | Story | Tag | Acceptance criteria |
|---|---|:--:|---|
| **C1** | As a Maintenance Manager, I want to upload a CSV of sensor readings so existing machine data can enter the system. | 🔴 | 100k rows ingest in under 30 s. Both long and wide CSV layouts accepted. |
| **C2** | As a Maintenance Manager, I want invalid rows reported with the reason so I can fix the file instead of guessing. | 🔴 | Rejections list row number, column and reason, downloadable. **Valid rows still commit.** |
| **C3** | As a Maintenance Manager, I want re-uploading a file to be safe so a double-click does not duplicate a month of data. | 🔴 | Same file twice → identical row count. |
| **C4** | As the system, I want to accept readings via API so the simulator and future integrations can push data. | 🔴 | JSON batch endpoint with the same validation rules as CSV. |
| **C5** | As a Maintenance Manager, I want to see my upload history so I can confirm what landed and when. | 🟡 | Batch list with counts and status; detail view exposes the error report. |

## Epic D — Monitoring & visualisation *(Phase 9)*

| ID | Story | Tag | Acceptance criteria |
|---|---|:--:|---|
| **D1** | As a Plant Manager, I want one screen answering "is production at risk?" so I can assess the plant in five seconds. | 🔴 | Dashboard renders under 2 s with 50 machines. The two worst machines are visible without scrolling. |
| **D2** | As any user, I want to see a machine's sensor trends over a selectable range so I can see how it is behaving. | 🔴 | 1h/24h/7d/30d/custom. Any range returns ≤ 500 points. 30 days does not freeze the browser. |
| **D3** | As any user, I want warning and alarm thresholds drawn on the chart so I can see how close to the limit a machine is. | 🔴 | Reference lines rendered from per-machine configuration. |
| **D4** | As any user, I want to see when data is missing or stale so I do not mistake silence for health. | 🔴 | Explicit empty state; last-reading age shown; a machine with no data shows `null` health, **never 100**. |
| **D5** | As any user, I want anomalous periods highlighted on the chart so detections are visible in context. | 🟡 | Anomalous windows shaded on the trend chart. |
| **D6** | As a Plant Manager, I want fleet health over time so I can tell whether things are improving. | 🟡 | Fleet-average health trend chart. |

## Epic E — Intelligence & explanation *(Phases 11–14)*

| ID | Story | Tag | Acceptance criteria |
|---|---|:--:|---|
| **E1** | As the system, I want to detect anomalies without labelled failure data so the product works from day one. | 🔴 | Isolation Forest per machine type, scored against per-machine baselines. Score normalised 0–1. Compared against a 3-sigma baseline, **with both results published**. |
| **E2** | As the system, I want to suppress single-window anomalies so users are not flooded with sensor noise. | 🔴 | 3-of-5 rule. Seven simulated days across 15 machines produce ≤ 20 alerts. |
| **E3** | As any user, I want a single 0–100 health score so machine condition is comparable at a glance. | 🔴 | Deterministic: identical inputs always give an identical score. Verified against hand-computed values and at every band boundary. |
| **E4** | As a Plant Manager, I want to see **why** a score is what it is so I can trust the number. | 🔴 | Component breakdown shows exactly where points were lost. Answers "why 63?" on screen. |
| **E5** | As a Maintenance Manager, I want a failure-risk probability with its horizon so I can judge urgency. | 🟡 | Risk 0–1, always displayed with horizon and model version. |
| **E6** | As a Maintenance Manager, I want the specific factors driving a prediction so I know what to inspect. | 🟡 | Top-N contributions with direction, in technician language — not raw feature names. |
| **E7** | As a reviewer, I want to see which models are active and how they performed so the ML claims are checkable. | 🟡 | Transparency page: version, training date, metrics, **and stated limitations**. |

## Epic F — Alerts *(Phase 15)*

| ID | Story | Tag | Acceptance criteria |
|---|---|:--:|---|
| **F1** | As a Maintenance Manager, I want alerts when a machine needs attention so I am not relying on inspection rounds. | 🔴 | Five rule types including **stale data**. Severity derived from band, criticality and rule type. |
| **F2** | As a Maintenance Manager, I want repeated conditions to update one alert rather than create hundreds. | 🔴 | Dedupe key with partial unique index; sustained condition increments `occurrence_count`. |
| **F3** | As a Maintenance Manager, I want alerts to close themselves when the condition clears so I am not tidying up manually. | 🔴 | Auto-resolve after N consecutive clear windows. |
| **F4** | As any user, I want to acknowledge an alert so colleagues know it is being handled. | 🔴 | Any role may acknowledge. Only Maintenance may resolve or dismiss. |
| **F5** | As a Maintenance Manager, I want each alert to carry its reasoning so I can triage without opening five screens. | 🔴 | Alert detail shows the source inference and its explanation. |

## Epic G — Maintenance workflow *(Phase 16)*

| ID | Story | Tag | Acceptance criteria |
|---|---|:--:|---|
| **G1** | As a Maintenance Manager, I want to create a work order directly from an alert so the link from prediction to action is preserved. | 🔴 | Task prefilled from the alert and permanently linked to it. |
| **G2** | As a Maintenance Manager, I want to assign work to a technician so ownership is unambiguous. | 🔴 | Assignment restricted to technicians. Assignee sees it; others get 404. |
| **G3** | As a Technician, I want to see only my assigned work so my list is actually my list. | 🔴 | Lists return own tasks only; another technician's task by ID returns **404**. |
| **G4** | As a Technician, I want to record what I actually found so the knowledge is not lost. | 🔴 | Completion requires a maintenance record. Form completable in **under 90 seconds**. |
| **G5** | As a Technician, I want to state whether the prediction was correct so the system can measure itself. | 🔴 | `prediction_verdict` captured on every completed task. |
| **G6** | As a Maintenance Manager, I want completing a task to resolve its alert so the loop closes without extra clicks. | 🔴 | Linked alert auto-resolves on completion. |
| **G7** | As any user, I want a machine's full maintenance history so recurring faults are visible. | 🔴 | Chronological timeline of tasks, records and costs. |
| **G8** | As a Plant Manager, I want MTTR, MTBF, downtime and cost so I can justify maintenance spend. | 🟡 | KPIs verified against hand-computed fixtures. |
| **G9** | As a reviewer, I want to see the model's live precision from technician verdicts so the feedback loop is demonstrable. | 🔴 | Precision computed as `TP / (TP + FP)` from recorded verdicts and surfaced in the UI. |

## Epic H — AI assistant *(Phase 17)*

| ID | Story | Tag | Acceptance criteria |
|---|---|:--:|---|
| **H1** | As a Technician, I want to ask why a machine is at risk in plain language so I do not have to interpret charts. | 🟡 | Answers grounded strictly in a server-assembled context pack, citing actual values. |
| **H2** | As a reviewer, I want the assistant to refuse to invent data so its answers are trustworthy. | 🟡 | Numbers in the response are validated against the context pack. Missing information is stated as missing, never guessed. |
| **H3** | As a security reviewer, I want the assistant unable to reach data the user cannot see. | 🟡 | Authorization runs **before** the LLM call. Prompt-injection attempts are refused. |
| **H4** | As any user, I want an answer even when the LLM is unavailable so the product is not hostage to a third party. | 🟡 | Template fallback generated from the same context pack. |

## Epic I — Demonstrability *(Phases 18, 22–25)*

| ID | Story | Tag | Acceptance criteria |
|---|---|:--:|---|
| **I1** | As the team, we want a simulator producing realistic degradation so we can demonstrate without a factory. | 🔴 | Six scenarios, physically correlated sensors, reproducible via `--seed`. |
| **I2** | As the team, we want to reset to a known demo state in one command so every demo starts identically. | 🔴 | `scripts/reset-demo.sh` completes in under 2 minutes on an empty database. |
| **I3** | As a reviewer, I want to try the product from a public URL with working credentials so I do not have to build it. | 🔴 | Live deployment, demo accounts for all four roles, credentials in the README. |
| **I4** | As a reviewer, I want to run it locally with one command so evaluating it is not an afternoon. | 🔴 | `docker compose up` from a clean clone, no manual steps. |
| **I5** | As the team, we want to trigger a degradation scenario live so the detection can be shown happening. | 🟡 | Admin-only endpoint, dev/demo profile only. |

## Epic Z — Explicitly rejected ⚫

Recorded so they stop being re-proposed. Each is its own project.

| ID | Story | Why not |
|---|---|---|
| **Z1** | Email / SMS / Slack notifications | Deliverability, providers and spam filtering — days of work for something shown once. In-app only. |
| **Z2** | Native mobile app for technicians | Doubles frontend work. A responsive web app covers it. |
| **Z3** | ERP / MES / SCADA integration | No test system exists; cannot be validated. |
| **Z4** | Real IoT hardware with MQTT | Weeks of driver debugging for what the simulator gives in three days. |
| **Z5** | Computer-vision defect detection | An entire second ML project. |
| **Z6** | Remaining-useful-life estimation in hours | Regression on data we do not have. Risk-within-horizon is the honest version. |
| **Z7** | Spare-parts inventory and procurement | Adjacent product, not this one. |

---

## Traceability

| Epic | Phase | Primary docs |
|---|---|---|
| A | 5 | [PERMISSION_MATRIX.md](PERMISSION_MATRIX.md) |
| B | 6 | [ARCHITECTURE.md §E](ARCHITECTURE.md) |
| C | 7 | [ARCHITECTURE.md §F](ARCHITECTURE.md) |
| D | 9 | [PRD.md §6](PRD.md) |
| E | 11–14 | [ARCHITECTURE.md §G](ARCHITECTURE.md) |
| F | 15 | [GLOSSARY.md](GLOSSARY.md) |
| G | 16 | [PERSONAS.md](PERSONAS.md) |
| H | 17 | [ARCHITECTURE.md §H](ARCHITECTURE.md) |
| I | 18, 22–25 | [ROADMAP.md](ROADMAP.md) |

> **Sanity check before closing Phase 0:** every one of the eight golden-path steps in [PRD.md §6](PRD.md) must be covered by at least one 🔴 MUST story above. If a step has no story, the story is missing. If a 🔴 story serves no golden-path step, question whether it is really a MUST.
