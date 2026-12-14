# MachinaGuard — Permission Matrix

> **Status:** v0.1 draft · Phase 0 · Enforced in Phase 5, tested as a parameterised suite
>
> This document is **the specification for the authorization test suite**. Every row becomes a test case: `(role, endpoint) → expected HTTP status`. Change a row here and a test must change with it.

---

## Roles

| Code | Name | Shorthand used below |
|---|---|---|
| `ADMIN` | System Administrator | **AD** |
| `PLANT_MANAGER` | Plant Manager | **PM** |
| `MAINTENANCE_MANAGER` | Maintenance Manager | **MM** |
| `TECHNICIAN` | Maintenance Technician | **TE** |

Legend: ✅ allowed · ❌ denied (403) · 🔸 allowed but **scoped to own records only**

---

## Rule 0 — tenant isolation overrides everything

Before any role check runs, every request is scoped to the caller's `organization_id`.

A request for a resource belonging to another organisation returns **404, never 403.**

> Returning 403 would confirm the resource exists, which leaks information across tenants. 404 reveals nothing. This applies to every endpoint in every table below, including those marked ✅ for all roles, and it is tested separately from the role matrix.

---

## 1. Organisation & factory

| Action | Endpoint | AD | PM | MM | TE |
|---|---|:--:|:--:|:--:|:--:|
| View organisation | `GET /organizations/current` | ✅ | ✅ | ✅ | ✅ |
| Update organisation | `PATCH /organizations/current` | ✅ | ❌ | ❌ | ❌ |
| List factories | `GET /factories` | ✅ | ✅ | ✅ | ✅ |
| Create factory | `POST /factories` | ✅ | ❌ | ❌ | ❌ |
| Update factory | `PATCH /factories/{id}` | ✅ | ❌ | ❌ | ❌ |
| Delete factory | `DELETE /factories/{id}` | ✅ | ❌ | ❌ | ❌ |

## 2. Users

| Action | Endpoint | AD | PM | MM | TE |
|---|---|:--:|:--:|:--:|:--:|
| List users | `GET /users` | ✅ | ✅ | ✅ | ❌ |
| View own profile | `GET /auth/me` | ✅ | ✅ | ✅ | ✅ |
| Invite user | `POST /users` | ✅ | ❌ | ❌ | ❌ |
| Change user role | `PATCH /users/{id}/role` | ✅ | ❌ | ❌ | ❌ |
| Disable user | `PATCH /users/{id}/status` | ✅ | ❌ | ❌ | ❌ |
| Change own password | `POST /auth/change-password` | ✅ | ✅ | ✅ | ✅ |

> MM and PM can *list* users because they need to assign work and see who is on shift. They cannot modify any of them.

## 3. Machines & sensor configuration

| Action | Endpoint | AD | PM | MM | TE |
|---|---|:--:|:--:|:--:|:--:|
| List machines | `GET /machines` | ✅ | ✅ | ✅ | ✅ |
| View machine detail | `GET /machines/{id}` | ✅ | ✅ | ✅ | ✅ |
| Register machine | `POST /machines` | ✅ | ❌ | ✅ | ❌ |
| Update machine | `PATCH /machines/{id}` | ✅ | ❌ | ✅ | ❌ |
| Update criticality only | `PATCH /machines/{id}/criticality` | ✅ | ✅ | ✅ | ❌ |
| Decommission machine | `DELETE /machines/{id}` | ✅ | ❌ | ✅ | ❌ |
| View sensor config | `GET /machines/{id}/sensors` | ✅ | ✅ | ✅ | ✅ |
| **Set sensor thresholds** | `PUT /machines/{id}/sensors` | ✅ | ❌ | ✅ | ❌ |
| List machine types | `GET /machine-types` | ✅ | ✅ | ✅ | ✅ |
| List sensor definitions | `GET /sensor-definitions` | ✅ | ✅ | ✅ | ✅ |

> **Criticality is split out deliberately.** Criticality is a *business* judgement about how much a machine matters to output — that is the Plant Manager's domain. Thresholds are an *engineering* judgement about what is normal for the hardware — that is Maintenance. Separating them is a small modelling decision that reflects how the roles actually divide, and it is a good thing to be able to explain.

## 4. Data ingestion

| Action | Endpoint | AD | PM | MM | TE |
|---|---|:--:|:--:|:--:|:--:|
| Upload CSV | `POST /ingestion/csv` | ✅ | ❌ | ✅ | ❌ |
| Ingest via API | `POST /ingestion/readings` | ✅ | ❌ | ✅ | ❌ |
| List upload batches | `GET /ingestion/batches` | ✅ | ✅ | ✅ | ❌ |
| View batch errors | `GET /ingestion/batches/{id}` | ✅ | ✅ | ✅ | ❌ |

## 5. Telemetry

| Action | Endpoint | AD | PM | MM | TE |
|---|---|:--:|:--:|:--:|:--:|
| Read sensor trends | `GET /machines/{id}/readings` | ✅ | ✅ | ✅ | ✅ |
| Read latest values | `GET /machines/{id}/readings/latest` | ✅ | ✅ | ✅ | ✅ |
| Read statistics | `GET /machines/{id}/readings/stats` | ✅ | ✅ | ✅ | ✅ |

> Telemetry is readable by everyone. A technician who cannot see the chart cannot diagnose the machine.

## 6. Intelligence

| Action | Endpoint | AD | PM | MM | TE |
|---|---|:--:|:--:|:--:|:--:|
| View health score | `GET /machines/{id}/health` | ✅ | ✅ | ✅ | ✅ |
| View health history | `GET /machines/{id}/health/history` | ✅ | ✅ | ✅ | ✅ |
| View anomalies | `GET /machines/{id}/anomalies` | ✅ | ✅ | ✅ | ✅ |
| View failure risk | `GET /machines/{id}/risk` | ✅ | ✅ | ✅ | ✅ |
| View explanation | `GET /machines/{id}/explanation` | ✅ | ✅ | ✅ | ✅ |
| View model registry | `GET /models` | ✅ | ✅ | ✅ | ✅ |
| **Force recompute** | `POST /intelligence/recompute` | ✅ | ❌ | ❌ | ❌ |

> Recompute is admin-only because it is an expensive operation and, in practice, a demo control rather than a business function.

## 7. Alerts

| Action | Endpoint | AD | PM | MM | TE |
|---|---|:--:|:--:|:--:|:--:|
| List alerts | `GET /alerts` | ✅ | ✅ | ✅ | ✅ |
| View alert detail | `GET /alerts/{id}` | ✅ | ✅ | ✅ | ✅ |
| Acknowledge alert | `POST /alerts/{id}/acknowledge` | ✅ | ✅ | ✅ | ✅ |
| Resolve alert | `POST /alerts/{id}/resolve` | ✅ | ❌ | ✅ | ❌ |
| **Dismiss alert** | `POST /alerts/{id}/dismiss` | ✅ | ❌ | ✅ | ❌ |
| Alert summary | `GET /alerts/summary` | ✅ | ✅ | ✅ | ✅ |

> **Acknowledge vs dismiss is the key distinction.** Acknowledging says "I have seen this" — anyone looking at it can do that. Dismissing says "this was not worth acting on" — that is a judgement about the system's correctness, and it belongs to Maintenance. A technician who could dismiss alerts could quietly bury the ones they did not want to work on.

## 8. Maintenance work orders

| Action | Endpoint | AD | PM | MM | TE |
|---|---|:--:|:--:|:--:|:--:|
| List tasks | `GET /maintenance/tasks` | ✅ | ✅ | ✅ | 🔸 own only |
| View task | `GET /maintenance/tasks/{id}` | ✅ | ✅ | ✅ | 🔸 own only |
| Create task | `POST /maintenance/tasks` | ✅ | ✅ ⚠️ | ✅ | ❌ |
| Create task from alert | `POST /maintenance/tasks/from-alert/{id}` | ✅ | ✅ ⚠️ | ✅ | ❌ |
| Update task | `PATCH /maintenance/tasks/{id}` | ✅ | ❌ | ✅ | ❌ |
| **Assign technician** | `POST /maintenance/tasks/{id}/assign` | ✅ | ❌ | ✅ | ❌ |
| Start task | `POST /maintenance/tasks/{id}/start` | ✅ | ❌ | ✅ | 🔸 own only |
| Complete task | `POST /maintenance/tasks/{id}/complete` | ✅ | ❌ | ✅ | 🔸 own only |
| Cancel task | `POST /maintenance/tasks/{id}/cancel` | ✅ | ❌ | ✅ | ❌ |
| **Record outcome** | `POST /maintenance/tasks/{id}/record` | ✅ | ❌ | ✅ | 🔸 own only |
| Machine history | `GET /machines/{id}/maintenance-history` | ✅ | ✅ | ✅ | ✅ |
| Maintenance KPIs | `GET /maintenance/stats` | ✅ | ✅ | ✅ | ❌ |

⚠️ **DECIDE TOGETHER (PRD Q3):** the two rows marked ⚠️ let a Plant Manager create work orders directly. The alternative is that they can only flag an alert, and the Maintenance Manager creates the order. Direct creation is simpler to build; routing through Maintenance reflects how plants actually operate and keeps one person owning the queue. **Resolve before Phase 5.**

### The 🔸 "own only" rule

For `TECHNICIAN`, "own" means `task.assigned_to == currentUser.id`.

- Listing returns **only** their assigned tasks — not a full list filtered in the UI.
- Requesting another technician's task by ID returns **404**, consistent with Rule 0. Do not return 403; it confirms the task exists.
- They may only `start`, `complete` and `record` on tasks assigned to them.

## 9. AI assistant

| Action | Endpoint | AD | PM | MM | TE |
|---|---|:--:|:--:|:--:|:--:|
| Ask a question | `POST /assistant/ask` | ✅ | ✅ | ✅ | ✅ |
| List conversations | `GET /assistant/conversations` | 🔸 own | 🔸 own | 🔸 own | 🔸 own |
| View conversation | `GET /assistant/conversations/{id}` | 🔸 own | 🔸 own | 🔸 own | 🔸 own |
| Suggested questions | `GET /assistant/suggestions` | ✅ | ✅ | ✅ | ✅ |

> **Critical:** the assistant may only ever see data the asking user could already read. Machine resolution and authorization happen **before** the LLM call. An admin's conversation is not readable by anyone else, including other admins — conversations are personal.

## 10. Audit & platform

| Action | Endpoint | AD | PM | MM | TE |
|---|---|:--:|:--:|:--:|:--:|
| View audit log | `GET /audit-logs` | ✅ | ❌ | ❌ | ❌ |
| Health check | `GET /actuator/health` | public | public | public | public |
| Trigger simulation (dev/demo only) | `POST /demo/simulate` | ✅ | ❌ | ❌ | ❌ |

---

## Expected status codes

| Situation | Status | Note |
|---|---|---|
| Allowed, succeeded | 200 / 201 / 204 | |
| No token / expired / tampered | **401** | |
| Valid token, role not permitted | **403** | |
| Resource in another organisation | **404** | Never 403 — see Rule 0 |
| Technician requesting another's task | **404** | Same reasoning |
| Validation failure | **400** | RFC-7807 problem detail |
| Business rule violation | **409** | e.g. duplicate `asset_code`, illegal state transition |

---

## How this becomes the test suite

In Phase 5, this file is transcribed into one parameterised test. Roughly 120 `(role, endpoint)` pairs across the tables above, plus the tenant-isolation and "own only" cases tested separately.

```
@ParameterizedTest
@CsvFileSource(resources = "/security/permission-matrix.csv")
void enforcesPermissionMatrix(String role, String method, String path, int expectedStatus)
```

Keep `permission-matrix.csv` in `backend/src/test/resources/security/` and keep it in step with this document. Being able to say *"our authorization rules are specified in a document and verified by 120 generated test cases"* is a genuinely strong interview answer — and it means a careless `@PreAuthorize` removal fails the build instead of shipping.

### Three tests that are not in the matrix but must exist

1. **Cross-tenant read** — org A user requests every org B resource type → 404 each time.
2. **Technician task isolation** — technician A requests technician B's task → 404; lists return only their own.
3. **Privilege escalation** — a non-admin attempting `PATCH /users/{id}/role` to promote themselves → 403, and no change is persisted.
