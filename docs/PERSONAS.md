# MachinaGuard — User Personas

> **Status:** v0.1 draft · Phase 0 · Companion to [PRD.md](PRD.md) and [PERMISSION_MATRIX.md](PERMISSION_MATRIX.md)
>
> Four roles. Each entry answers three questions: **what do they see**, **what do they do**, and **what blocks them today**. The last one is the important one — it is the thing MachinaGuard has to remove.

---

## Why four roles and not two

A simpler product would have "admin" and "user". We have four because the *decision* and the *work* are genuinely separated in a factory:

- The person who notices a problem is not the person who prioritises it.
- The person who prioritises it is not the person who fixes it.
- The person who fixes it holds the knowledge that nobody writes down.

That last point is what the **prediction verdict** exists to capture. Collapsing roles would lose it.

---

## 1. System Administrator

**Representative:** Rahul, 29 — IT / systems person, often the only technical staff member, frequently also handling the network, the ERP and the printers.

| | |
|---|---|
| **Technical level** | High. Comfortable with configuration, CSV, credentials. |
| **Frequency of use** | Rarely — intense during setup, then near-zero. |
| **Primary screen** | Admin pages: users, factories, machines. |

**What they see:** organisation settings, the factory list, the user list with roles, the full machine registry, the audit log.

**What they do:** initial setup — create factories, invite users and assign roles, register machines, configure which sensors each machine has and what their warning and alarm thresholds are. Then they disappear until someone joins or leaves.

**What blocks them today:** nothing in particular — they are not the user with the pain. They are the user whose *cooperation is required* before anyone else can use the product.

> **Design consequence:** setup must be completable in one sitting, in under an hour, without documentation. If onboarding is painful, the product never reaches the people it is for. A bulk CSV import for the machine registry matters more here than any dashboard polish.

---

## 2. Plant Manager

**Representative:** Meera, 44 — responsible for output, delivery dates and the maintenance budget. Reads dashboards; does not read logs.

| | |
|---|---|
| **Technical level** | Low to moderate. Reads charts fluently; will not read JSON. |
| **Frequency of use** | Daily, briefly — a few minutes each morning. |
| **Primary screen** | Fleet dashboard. |

**What they see:** fleet health at a glance, how many machines sit in each band, open alerts by severity, open work orders, downtime and cost trends, MTTR and MTBF.

**What they do:** scan for risk each morning. Escalate when something critical is being ignored. Justify maintenance spend upward. Answer "can we commit to this delivery date?"

**What blocks them today:**
- They learn a machine has failed **from the production floor calling them**, not from any system.
- They cannot answer "which machine is most likely to cost us an order this month?" with anything but instinct.
- Maintenance spend is defensible only after the fact — there is no way to show a repair was *avoided*.

> **Design consequence:** this persona needs **one screen that answers "is production at risk?" in five seconds**. Not a report. Not a configurable dashboard. One screen, colour-coded, with the two worst machines visible without scrolling.
>
> ⚠️ **DECIDE TOGETHER (Q3):** can a Plant Manager create work orders directly, or only flag an alert for the Maintenance Manager's attention? Creating them directly is simpler to build; routing through the Maintenance Manager reflects how plants actually work. The draft matrix currently lets them create — challenge it.

---

## 3. Maintenance Manager

**Representative:** Suresh, 38 — ex-technician, promoted. Knows the machines personally. The single most important user of this product.

| | |
|---|---|
| **Technical level** | Moderate. Deeply expert in machines, not in software. |
| **Frequency of use** | Many times per day. This is a primary work tool. |
| **Primary screen** | Alerts list, then the task board. |

**What they see:** every alert with severity and age, machine detail with trends and explanations, the task board by status, technician assignments and workload, maintenance history per machine.

**What they do:** triage alerts — decide what is real and what is noise. Prioritise against production schedule and machine criticality. Create work orders and assign technicians. Review completed work. Decide whether a machine can run until the weekend or must stop now.

**What blocks them today:**
- Everything arrives as a surprise. Planning is impossible, so maintenance is permanently interrupt-driven.
- No evidence base for prioritisation — the loudest complaint wins, not the highest risk.
- Alarm panels cry wolf, so they are routinely ignored. **Alert fatigue has already destroyed trust in the existing tooling.**
- Historical maintenance knowledge sits in a technician's head and leaves with them.

> **Design consequence — the most important one in this document:** this persona has *already been burned by a system that over-alerted*. If MachinaGuard fires 40 alerts in a demo week, it reads as broken, not sensitive. Deduplication, k-of-n suppression and auto-resolve are not polish; they are the difference between a tool that gets used and one that gets muted.
>
> Second consequence: every alert must carry **its reasoning**, not just its verdict. "Vibration anomaly detected" is ignorable. "Vibration RMS is 140% above this machine's own baseline and has been rising for six days" is actionable.

---

## 4. Maintenance Technician

**Representative:** Arjun, 26 — hands on the machine. Phone in pocket, gloves on, workshop terminal shared with three others.

| | |
|---|---|
| **Technical level** | Low for software, very high for machines. |
| **Frequency of use** | Several times per shift, in short bursts. |
| **Primary screen** | My assigned tasks. |

**What they see:** only their own assigned work orders, the machine detail for those machines, the explanation of why the system is concerned, and that machine's past repair history.

**What they do:** pick up an assigned task, inspect the machine, perform the repair, then record what was actually found — findings, action taken, root cause, parts, hours, downtime — and critically, **whether the system's prediction was correct**.

**What blocks them today:**
- Dispatched with no context. "Go look at CNC-004" with no indication of what to look at.
- Their findings go into a paper register nobody reads, so the same fault is diagnosed from scratch next time.
- No feedback loop — nobody ever tells them whether the alert that sent them was right, and nobody asks them either.

> **Design consequence:** the outcome form is the highest-value form in the entire product, and it will be filled in on a shared terminal by someone wearing gloves who wants to get back to work. It must be **short, mostly dropdowns, and completable in under 90 seconds**. If it takes five minutes, it will be filled with garbage or skipped — and `prediction_verdict`, the field that makes the whole feedback loop work, is the first thing to be left blank.
>
> This is the persona most likely to be designed badly, because they are the least like us.

---

## Role interaction — the golden path

```
  Sensor data arrives
          │
          ▼
  System detects anomaly, health score drops, alert raised
          │
          ▼
  MAINTENANCE MANAGER  ── reviews alert, reads explanation, judges it real
          │
          ├──► creates work order, assigns ──► TECHNICIAN
          │                                        │
          │                                   inspects, repairs
          │                                        │
          │                                   records outcome
          │                                   + prediction verdict
          │                                        │
          ▼                                        ▼
  PLANT MANAGER  ◄──── alert auto-resolves, health recovers,
  sees risk cleared        model precision updates
  and cost recorded
```

`SYSTEM ADMINISTRATOR` sits outside this loop entirely — they made it possible and then stepped away.

---

## What each role must never be able to do

Stated here in plain language; enforced in [PERMISSION_MATRIX.md](PERMISSION_MATRIX.md) and tested in Phase 5.

| Role | Must never |
|---|---|
| All roles | See *any* data belonging to another organisation. Zero exceptions. |
| Plant Manager | Change sensor thresholds, or manage users |
| Maintenance Manager | Create, disable or re-role users |
| Technician | See or act on another technician's tasks; dismiss alerts; register or decommission machines; change thresholds |
| System Administrator | — (full access within their own organisation only) |

> **Note on Technician restrictions:** a technician *can* acknowledge an alert — they are looking at it. They cannot **dismiss** it, because dismissal is a judgement that the alert was not worth acting on, and that is the Maintenance Manager's call. This distinction is small, defensible, and exactly the kind of detail that shows a role model was thought about rather than copied.
