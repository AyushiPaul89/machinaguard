# MachinaGuard — Glossary

> **Status:** v0.1 draft · Phase 0
>
> **Why this file exists:** in week 12 one of you will say "the health score is wrong" and mean something different from what the other hears. These definitions prevent that. If a term is used in code, in the UI, or in a commit message, it means **exactly** what it means here.
>
> **Test for this document:** separately, each of you answers "what does health score 63 mean?" If the answers differ, this file is not done.

---

## Core intelligence terms

### Anomaly
A **5-minute feature window whose behaviour does not match what this machine type normally does**, as judged by the unsupervised model against the machine's own learned baseline.

- An anomaly is a property of a *window*, not of a machine. "CNC-004 is anomalous" is shorthand for "recent windows for CNC-004 were flagged anomalous."
- An anomaly is **not** a failure, not a prediction, and not necessarily a problem. A machine running a different job than usual will look anomalous and be perfectly healthy.
- A single anomalous window raises **nothing**. See *k-of-n suppression*.

### Anomaly score
A number from **0.0 to 1.0** where higher means more unusual. Normalised via a percentile transform fitted at training time, so `0.9` means the same thing on every machine and every model version. The raw scikit-learn output is unbounded and negative and must never be exposed.

### Baseline
**This specific machine's own healthy normal**, learned per sensor from its first N days of `normal` data and stored as `baseline_mean` and `baseline_std` on `machine_sensors`.

> A CNC running steadily at 65 °C may be entirely normal for one unit and alarming for another. Baselines are per-machine; models are per-machine-type. This distinction matters more to accuracy than the choice of algorithm.

### Failure risk
A **probability from 0.0 to 1.0 that this machine will fail within the prediction horizon**, produced by the supervised model. Not a severity, not a score, not a percentage of health. Always stated with its horizon: "0.72 within 24 hours."

### Prediction horizon
The forward-looking window a failure-risk figure refers to. **Default 24 hours.** ⚠️ Confirm in Phase 13 (PRD Q4). Must appear next to any risk figure in the UI — a probability without a horizon is meaningless.

### Health score
A single number from **0 to 100** describing current machine condition, where **100 is perfect**.

It is a **deterministic weighted formula**, not a model output. Given identical inputs it always produces an identical number, and every component of the calculation is stored so the arithmetic can be shown on screen.

```
health = 100 − (0.30 × anomaly)   − (0.30 × risk)
             − (0.15 × trend)     − (0.15 × threshold)
             − (0.10 × maintenance)      clamped to [0, 100]
```

> **"Health score 63" means:** this machine lost 37 points, and the breakdown says exactly where they went. It does **not** mean "63% likely to fail", "63% of its life remaining", or "63% efficiency". If anyone on the team says any of those, correct them.

### Health band
A label derived from the health score.

| Band | Range |
|---|---|
| `HEALTHY` | 85 – 100 |
| `GOOD` | 70 – 84 |
| `WARNING` | 45 – 69 |
| `CRITICAL` | 0 – 44 |

⚠️ **Provisional.** Tune against simulator data in Phase 12 and record the reasoning (PRD Q2).

Two rules attach to bands:
- **Hysteresis:** moving *up* a band requires clearing the boundary by 3 points, so a machine sitting at 69.8 does not flicker between `WARNING` and `GOOD` every five minutes.
- **Criticality escalation** shifts the *band*, never the score. A `CRITICAL`-criticality machine at 72 is escalated to `WARNING`; a `LOW`-criticality machine at 72 stays `GOOD`. The score stays physical; criticality stays a business overlay.

### Criticality
How much this machine matters **to production output** — `LOW`, `MEDIUM`, `HIGH`, `CRITICAL`. A business judgement owned by the Plant Manager, not an engineering one. It never changes a health score; it changes how urgently a given score is treated.

### Explanation
The **ranked list of features that drove a specific prediction**, with each one's contribution and direction, translated into technician language.

- For failure risk: SHAP values from `TreeExplainer`.
- For anomalies: deviation-based attribution (`|z_score_vs_baseline|` weighted by training importance) — SHAP on Isolation Forest is unreliable, and this is both simpler and more directly explainable.
- An explanation says *what the model reacted to*. It is **not a diagnosis**. "Consistent with bearing wear" is allowed; "the bearing has failed" is not.

### Feature window
A fixed **5-minute bucket** of resampled readings for one machine, from which all model inputs are computed. The atomic unit of everything downstream: anomalies, risk and explanations all attach to a window.

### Feature order
The **frozen, ordered list of feature names** that both training and inference must build identically. 🔒 Changing it requires a new model version. Violating it causes training/serving skew — the single most common cause of "it worked in the notebook."

### k-of-n suppression
The rule that a machine is only treated as anomalous when **3 of the last 5 windows** were flagged. Single-window anomalies are almost always sensor noise. Without this, a demo fires dozens of alerts and reads as broken rather than sensitive.

---

## Workflow terms

### Alert
A **system-generated notification that a condition requiring human attention exists**, with a lifecycle: `OPEN → ACKNOWLEDGED → RESOLVED | DISMISSED`.

Five types: threshold breach · anomaly detected · high failure risk · health degradation · **stale data**.

> **Stale data is an alert, not an absence of one.** A machine that stopped reporting is a bigger problem than one reporting high vibration, and forgetting this is how real monitoring systems miss outages.

### Deduplication
Re-triggering an existing condition increments `occurrence_count` and updates `last_triggered_at` on the **existing** alert rather than creating a new one, keyed on `dedupe_key`. Without it, a sustained condition produces 288 identical alerts per machine per day.

### Acknowledge / Resolve / Dismiss
Three different things. Do not conflate them in code or UI copy:

| Term | Means |
|---|---|
| **Acknowledge** | "I have seen this." Any role. Does not close the alert. |
| **Resolve** | "The underlying condition is fixed." Closes it. Also happens automatically when the condition clears. |
| **Dismiss** | "This was not worth acting on." Closes it as a judgement that the system was wrong or irrelevant. Maintenance Manager only. |

### Work order / Maintenance task
The same thing. **"Work order" in all UI copy; `MaintenanceTask` in code.** Pick one per context and never mix them in the same sentence.

A unit of maintenance work with an owner and a strict state machine:
`OPEN → ASSIGNED → IN_PROGRESS → COMPLETED`, plus `CANCELLED` from any non-terminal state. Every other transition is rejected.

### Maintenance record
The **outcome** of a completed work order — exactly one per completed task. Findings, action taken, root cause, parts, labour hours, cost, downtime, outcome, and the prediction verdict.

### Prediction verdict
The technician's answer to **"was the system right to flag this?"** — `TRUE_POSITIVE`, `FALSE_POSITIVE` or `UNCLEAR`.

> The single most important field in the schema. It closes the loop from prediction to measured accuracy, and it is the source of the live model-precision figure. If this field is routinely left blank, the product's core claim is unsupported — which is why the outcome form must take under 90 seconds to fill in.

### Downtime
**Minutes the machine was unavailable for production**, recorded by the technician on the maintenance record.

⚠️ **DECIDE TOGETHER:** does downtime start when the machine stopped, or when work began? These differ by hours when a fault is found on Friday and fixed on Monday. The draft assumes **machine stopped → machine running again**, because that is what costs money. Agree explicitly, because MTTR depends on it.

### MTTR — Mean Time To Repair
Average `completed_at − started_at` across completed work orders. Measures **team responsiveness**.

### MTBF — Mean Time Between Failures
Average interval between consecutive corrective work orders on the same machine. Measures **machine reliability**.

> These are frequently confused. MTTR is about your team; MTBF is about the hardware.

### Model precision (live)
`TRUE_POSITIVE / (TRUE_POSITIVE + FALSE_POSITIVE)` computed from prediction verdicts. Distinct from the precision reported at training time — this one is measured from real technician feedback, which is why it is worth displaying.

---

## Data & platform terms

### Reading
One measured value: machine, sensor code, timestamp, value. Stored **long-format**, one row per sensor per timestamp.

### Ingestion batch
One upload or API submission, with per-row accept/reject counts and an error report. **Partial success is correct behaviour** — valid rows commit even when others are rejected.

### Idempotent ingestion
Re-uploading the same file produces **zero** duplicate rows, enforced by `UNIQUE (machine_id, sensor_code, recorded_at)`.

### Downsampling
Server-side aggregation of readings into time buckets so any range returns ≤ 500 points. Min and max are returned alongside the average so that spikes survive. A 7-day raw window is ~120k points and will both freeze the browser and produce an unreadable chart.

### Tenant / Organisation
The same thing — one customer company. Every root table carries `organization_id`, and every query filters on it. Cross-tenant access returns 404, never 403.

### Model version
A trained artifact plus its full metadata: algorithm, scope, training date, row count, hyperparameters, metrics, feature version. Immutable once created; a retrain produces a new version.

### Scope (of a model)
`GLOBAL`, `MACHINE_TYPE` or `MACHINE`. We use **`MACHINE_TYPE`** — global mixes incomparable physics, per-machine starves on data, and per-machine *baselines* already handle individual variation.

### Simulator
The Python generator producing synthetic sensor data across six degradation scenarios. **All simulator data is synthetic and must be declared as such** in the README and model card.

---

## Terms we deliberately do not use

| Avoid | Why | Say instead |
|---|---|---|
| "AI predicts the failure" | The LLM predicts nothing; the ML models do | "the model estimates failure risk" |
| "Accuracy" | Useless on rare-event data; invites a misleading number | "precision / recall / PR-AUC" |
| "Real-time" | We run on a 5-minute cycle | "near-real-time" or state the interval |
| "Digital twin" | We do not simulate machine physics | "machine health model" |
| "Predictive maintenance AI" | Marketing phrasing, says nothing | describe the actual mechanism |
| "Smart" (anything) | Means nothing | name the behaviour |
| "RUL" / "remaining useful life" | Explicitly out of scope — it is hours-to-failure regression, not classification | "failure risk within 24 h" |
