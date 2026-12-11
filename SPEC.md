# MediConnect Missed Appointment Recovery — Specification

> STATUS: **DRAFT FOR HUMAN APPROVAL.** No feature code may be written until a qualified clinical/product owner
> approves this document and resolves §16. Values marked **[PROPOSED]** are engineering defaults, *not* approved
> policy. Items marked **[OPEN]** are listed in §16 and must be decided by a human.
> Inputs read: `.github/copilot-instructions.md`, `PROMPTS.md`, current repo.
> **Current implementation gaps:** `REVIEW.md` and `FINDINGS-TRACEABILITY.md` track repository review findings. The
> Patient module covers only name, date of birth and phone; preferredChannel, consent and pushToken policy remains open.
> §5.1 and this specification still need human approval.

## 1. Purpose and scope
**Objective.** Reduce care gaps caused by missed appointments by (a) detecting no-shows reliably, (b) promptly offering
consent-gated recovery outreach and a priority re-booking slot, (c) measuring whether recovery succeeded, and
(d) escalating chronic no-show patients to a care coordinator.

**In scope:** no-show detection, recovery outreach, rebooking linkage, recovery expiry, chronic no-show care-gap alerts,
admin analytics, audit, batch scanning. **Out of scope:** clinical triage, billing, patient-facing UI, authentication
provider/token issuance, real SMS/push vendors (interfaces only), appointment creation UI.

**Success measure:** a recovery is *successful only if* the patient attends a same-patient rebooked appointment within
7 days (see §4.3). Outreach sent, or rebooking alone, is never counted as success.

## 2. Actors, roles, clinic boundaries, authentication
JWT (validated by the implemented security module; production identity-provider behavior remains deployment-dependent):
- Algorithm **RS256 only**; reject `alg:none` and all other algorithms; verify signature; validate `iss`, `aud`, `exp`,
  `iat`, `nbf` (clock skew ≤ 60 s [PROPOSED]).
- Required claims: `clinic_id` (UUID), `role`, `scope`, `sub`. Missing/invalid → 401.

| Role | Allowed scopes | Capabilities |
|------|----------------|--------------|
| `ADMIN` | `scan:run`, `analytics:read` | Trigger scan; read analytics for own clinic only |
| `SCHEDULER` | `scan:run` | Trigger scan for own clinic |
| `CLINICIAN` | `recovery:read` | Read recovery status for appointments where assigned (providerId = own provider) in own clinic |
| `PATIENT` | `recovery:read` | Read recovery status for own appointments only (patientId = own patient link) |
| `SYSTEM` (internal) | n/a | Internal booking/attendance events; not an HTTP role |

Every query is scoped by `clinic_id` from the token, never from the request. Cross-clinic access → 403 (§8.4).
Clinician access requires the clinician to be assigned to the clinic **and** to the appointment [OPEN Q9: care-team
access beyond the assigned provider].

## 3. Workflow (happy path)
1. `detectNoShows` runs on schedule/trigger; finds eligible appointments (ended, still `scheduled`, no attendance, not
   validly cancelled).
2. `processNoShowBatch` marks each `no-show`, sets `noShowTimestamp`, creates a `RecoveryRecord` (`pending`), and
   writes an `OutboxEvent` plus `AuditEvent` in the same transaction.
3. `countRecentNoShows` / `determineChronicNoShow` evaluate the 90-day history; chronic → `escalateCareGap`.
4. `initiateRecoveryOutreach` (consent-gated) sends SMS or push with priority-slot offer; sets
   `recoveryOutreachTimestamp`, `recoveryStatus=outreached`.
5. `processAppointmentBooking`: same patient books a new appointment → link `rebookedAppointmentId`,
   `recoveryStatus=rebooked`.
6. `processAppointmentAttendance`: rebooked appointment attended within 7 days → original `status=recovered`,
   `recoveryStatus=attended`.
7. `expireRecoveries`: window elapsed without attended rebooking → `recoveryStatus=expired`.

## 4. Clinical and business rules
### 4.1 No-show definition (all must hold)
1. `scheduledEndTime + gracePeriod ≤ now` (UTC) — grace **[OPEN Q2; PROPOSED 0 until approved]**.
2. `status = scheduled`.
3. No attendance record/event exists for the appointment (see delayed attendance §10.3).
4. Not validly cancelled: no cancellation received on or before the cancellation cut-off **[OPEN Q1]**. A cancellation
   after the cut-off is *not* valid and does not prevent no-show; this is clinically sensitive and needs approval.
Cancelled appointments (`status=cancelled`) are never no-shows. Appointments with null `scheduledEndTime` are invalid
and rejected at creation (column is NOT NULL).

### 4.2 Chronic no-show
A patient is chronic if **≥ 3** no-shows exist in a 90-day window **including the current** one. Window:
`[current.scheduledStartTime − 90 days, current.scheduledStartTime]`, UTC, both ends inclusive **[PROPOSED; OPEN Q6
window anchor]**. Only `no-show` status counts; `recovered` appointments are counted as no-shows historically
**[OPEN Q7]**. Count is clinic-scoped **[OPEN Q8: cross-clinic history]**.

### 4.3 Recovery
- Eligibility: appointment `no-show`, `recoveryStatus=pending`, patient has valid consent for the channel (§12.2).
- Channels: SMS or push, per patient preference; fail closed if consent unknown/revoked.
- Priority slot: request via scheduling interface; priority policy **[OPEN Q5]**; no invented policy.
- Same-patient rebooking only: `rebooked.patientId == original.patientId`; otherwise reject with `REBOOK_PATIENT_MISMATCH`.
- **Success iff** rebooked appointment is `attended` within 7 days. Window anchor `noShowTimestamp` + 7 × 24 h
  **[PROPOSED; OPEN Q3: anchor — noShowTimestamp vs. outreach vs. rebooked start]**.
- Expiration: not attended within the window → `expired`.
- Outreach content: templates are minimum-necessary, with no diagnosis, provider specialty or clinical detail
  **[OPEN Q4: approved wording]**.

## 5. Data model
Conventions: UUID PKs (`uuid`); timestamps `timestamptz` stored/processed in **UTC** (`Instant`); `version bigint NOT NULL`
(JPA `@Version`) on mutable rows; created/updated timestamps NOT NULL. PHI classes: **PHI-direct** (identifies person),
**PHI-linking** (links a person to care/time/place), **Sensitive-sec** (security data), **None**. PHI-direct fields are
encrypted at the application layer using a vetted KMS/envelope scheme with keys outside the DB **[OPEN Q10: approved
mechanism]**; DB and backups are also volume-encrypted. No PHI in logs.

### 5.1 Patient (`patient`) — PHI (new; minimal set, field list needs approval)
| Field | Type | Null | PHI | Notes |
|---|---|---|---|---|
| id | uuid | NO | PHI-linking | PK |
| clinicId | uuid | NO | PHI-linking | FK clinic scope |
| givenName, familyName | varchar(100) enc. | NO | PHI-direct | encrypted |
| dateOfBirth | date enc. | NO | PHI-direct | encrypted |
| phoneNumber | varchar enc. | YES | PHI-direct | SMS target; encrypted |
| pushToken | varchar enc. | YES | Sensitive-sec/PHI | encrypted; rotate |
| preferredChannel | enum SMS/PUSH/NONE | NO | PHI-linking | default NONE |
| smsConsent, pushConsent | enum GRANTED/REVOKED/UNKNOWN | NO | PHI-linking | default UNKNOWN; consent change time `consentUpdatedAt timestamptz NOT NULL` |
| deletedAt | timestamptz | YES | None | soft delete marker |
| version, createdAt, updatedAt | bigint/timestamptz | NO | None | |

### 5.2 Appointment (`appointment`) — PHI-linking
| Field | Type | Null | Constraint/Relation |
|---|---|---|---|
| id | uuid | NO | PK |
| patientId | uuid | NO | FK → patient.id |
| providerId | uuid | NO | external provider reference |
| clinicId | uuid | NO | clinic scope |
| scheduledStartTime | timestamptz | NO | UTC |
| scheduledEndTime | timestamptz | NO | CHECK end > start |
| appointmentType | varchar(20) | NO | IN_PERSON \| TELEHEALTH |
| status | varchar(20) | NO | SCHEDULED \| ATTENDED \| NO_SHOW \| CANCELLED \| RECOVERED |
| cancelledAt | timestamptz | YES | needed for §4.1 cut-off [PROPOSED addition] |
| attendedAt | timestamptz | YES | attendance evidence |
| noShowTimestamp | timestamptz | YES | set once when marked; NOT NULL iff status in (NO_SHOW, RECOVERED) |
| recoveryOutreachTimestamp | timestamptz | YES | set when outreach sent |
| rebookedAppointmentId | uuid | YES | self FK; **UNIQUE** (partial, where not null) |
| recoveryStatus | varchar(20) | YES | PENDING \| OUTREACHED \| REBOOKED \| ATTENDED \| EXPIRED; NULL unless no-show |
| version | bigint | NO | optimistic lock |
Legal status transitions: SCHEDULED→{ATTENDED, NO_SHOW, CANCELLED}; NO_SHOW→{RECOVERED}; ATTENDED/CANCELLED/RECOVERED
terminal. NO_SHOW→ATTENDED (late attendance, §10.3) is allowed only by explicit correction rule **[OPEN Q11]**.
recoveryStatus transitions: PENDING→OUTREACHED→REBOOKED→ATTENDED; PENDING/OUTREACHED/REBOOKED→EXPIRED;
PENDING→REBOOKED allowed (patient rebooks without outreach).

### 5.3 RecoveryRecord (`recovery_record`) — PHI-linking
| Field | Type | Null | Notes |
|---|---|---|---|
| id | uuid | NO | PK |
| appointmentId | uuid | NO | FK, **UNIQUE** (one record per no-show: idempotency) |
| clinicId | uuid | NO | scope |
| patientId | uuid | NO | FK |
| rebookedAppointmentId | uuid | YES | FK |
| status | varchar(20) | NO | mirrors recoveryStatus |
| windowStart, windowEnd | timestamptz | NO | 7-day window [PROPOSED] |
| outcomeAt | timestamptz | YES | attended/expired time |
| version, createdAt, updatedAt | | NO | |

### 5.4 RecoveryOutreach (`recovery_outreach`) — PHI-linking (no message body stored)
| Field | Type | Null | Notes |
|---|---|---|---|
| id | uuid | NO | PK |
| recoveryRecordId | uuid | NO | FK |
| clinicId, patientId | uuid | NO | scope |
| channel | varchar(10) | NO | SMS \| PUSH |
| templateId | varchar(50) | NO | approved template ref only, not content |
| status | varchar(20) | NO | QUEUED \| SENT \| FAILED \| SKIPPED_NO_CONSENT |
| attemptCount | int | NO | ≥0, ≤ configured max |
| providerMessageRef | varchar(100) | YES | opaque vendor id, no PHI |
| failureCode | varchar(50) | YES | |
| idempotencyKey | varchar(100) | NO | UNIQUE (recoveryRecordId + channel + attemptNumber) |
| createdAt, sentAt | timestamptz | NO/YES | |

### 5.5 CareGapAlert (`care_gap_alert`) — PHI-linking
| Field | Type | Null | Notes |
|---|---|---|---|
| id | uuid | NO | PK |
| clinicId, patientId | uuid | NO | scope |
| triggerAppointmentId | uuid | NO | FK; with `alertType` UNIQUE (idempotent) |
| alertType | varchar(30) | NO | CHRONIC_NO_SHOW |
| noShowCount | int | NO | ≥3 |
| windowStart, windowEnd | timestamptz | NO | |
| status | varchar(20) | NO | OPEN \| ACKNOWLEDGED \| CLOSED \| DELIVERY_FAILED |
| coordinatorRef | varchar(100) | YES | opaque |
| version, createdAt | | NO | |

### 5.6 AuditEvent (`audit_event`) — separate, access-controlled, append-only, no PHI
| Field | Type | Null | Notes |
|---|---|---|---|
| id | uuid | NO | PK |
| occurredAt | timestamptz | NO | UTC |
| actorId, actorRole | varchar | NO | `SYSTEM` for batch |
| clinicId | uuid | NO | |
| action | varchar(50) | NO | e.g. NO_SHOW_MARKED, RECOVERY_READ, OUTREACH_SENT |
| resourceType, resourceId | varchar/uuid | NO | opaque reference only |
| outcome | varchar(20) | NO | SUCCESS \| DENIED \| FAILURE |
| correlationId | uuid | NO | non-identifying |
No UPDATE/DELETE grants for the application role. Retention **[OPEN Q4b]**.

### 5.7 ScanCheckpoint (`scan_checkpoint`) — None
| Field | Type | Null | Notes |
|---|---|---|---|
| id | uuid | NO | PK |
| clinicId | uuid | NO | |
| scanName | varchar(50) | NO | NO_SHOW_DETECTION; UNIQUE(clinicId, scanName) |
| lastEndTime | timestamptz | YES | cursor part 1 |
| lastAppointmentId | uuid | YES | cursor part 2 (tie-breaker) |
| scanRunId | uuid | NO | current run |
| status | varchar(20) | NO | RUNNING \| COMPLETED \| FAILED |
| leaseOwner, leaseExpiresAt | varchar/timestamptz | YES | single-runner lease |
| processedCount, failedCount | bigint | NO | |
| version, updatedAt | | NO | |

### 5.8 OutboxEvent (`outbox_event`) — PHI-linking (payload IDs only, no names/phones)
| Field | Type | Null | Notes |
|---|---|---|---|
| id | uuid | NO | PK |
| aggregateType, aggregateId | varchar/uuid | NO | |
| eventType | varchar(50) | NO | NO_SHOW_DETECTED, OUTREACH_REQUESTED, CARE_GAP_RAISED, … |
| payload | jsonb | NO | IDs and timestamps only |
| idempotencyKey | varchar(100) | NO | **UNIQUE** |
| status | varchar(20) | NO | PENDING \| PUBLISHED \| FAILED |
| attemptCount | int | NO | |
| nextAttemptAt | timestamptz | NO | |
| createdAt, publishedAt | | NO/YES | |

Relationships: Patient 1—N Appointment; Appointment 1—0..1 RecoveryRecord; RecoveryRecord 1—N RecoveryOutreach;
Appointment 0..1—1 Appointment (rebooked, self-ref); Patient 1—N CareGapAlert.

## 6. Indexes (must match in JPA `@Table(indexes=…)` **and** Flyway; names/columns/order/uniqueness verified identical)
| # | Name | Table | Type | Columns (in order) | Supported query / justification |
|---|---|---|---|---|---|
| 1 | `idx_appt_scan_eligible` | appointment | B-tree composite, non-unique | `clinic_id, status, scheduled_end_time, id` | Eligible scan: `WHERE clinic_id=? AND status='SCHEDULED' AND scheduled_end_time <= ? AND (scheduled_end_time,id) > (?,?) ORDER BY scheduled_end_time,id LIMIT ?` — equality prefix, range on end time, `id` tie-breaker for keyset |
| 2 | `idx_appt_patient_history` | appointment | B-tree composite, non-unique | `clinic_id, patient_id, status, scheduled_start_time` | 90-day history: `WHERE clinic_id=? AND patient_id=? AND status='NO_SHOW' AND scheduled_start_time BETWEEN ? AND ?` |
| 3 | `uq_appt_rebooked` | appointment | unique partial B-tree | `rebooked_appointment_id WHERE NOT NULL` | one original per rebooked appointment |
| 4 | `uq_recovery_appointment` | recovery_record | unique | `appointment_id` | idempotent record creation |
| 5 | `idx_recovery_expiry` | recovery_record | B-tree | `clinic_id, status, window_end, id` | `expireRecoveries` scan |
| 6 | `uq_outbox_idem` | outbox_event | unique | `idempotency_key` | duplicate events |
| 7 | `idx_outbox_pending` | outbox_event | B-tree | `status, next_attempt_at, id` | dispatcher poll |
| 8 | `uq_scan_checkpoint` | scan_checkpoint | unique | `clinic_id, scan_name` | one checkpoint per scan |
| 9 | `idx_audit_clinic_time` | audit_event | B-tree | `clinic_id, occurred_at, id` | audit queries |
| 10 | `idx_noshow_analytics` | appointment | B-tree | `clinic_id, no_show_timestamp, id WHERE no_show_timestamp IS NOT NULL` | analytics keyset |
Indexes 1 and 2 are mandatory; 3-10 are [PROPOSED]. Acceptance: a test compares JPA metadata to the Flyway-migrated
`pg_indexes` definitions; `EXPLAIN` of the scan and history queries on seeded data uses indexes 1 and 2.
Flyway: `V1__patient_appointment.sql`, `V2__recovery_outreach_caregap.sql`, `V3__audit_outbox_checkpoint.sql`,
`V4__indexes.sql`; `ddl-auto=validate` only; no manual edits of applied migrations.

## 7. Service operations
General: all methods authorize in the service path, scope by clinicId, emit an audit event, and never log PHI. Errors
use the machine codes in §8.5. "TX" = transaction boundary.

| Operation | Inputs | Outputs | Rules | Errors | TX |
|---|---|---|---|---|---|
| `detectNoShows(clinicId, runId, now)` | clinic, run id, UTC `now` | `ScanSummary{scanned, marked, skipped, failed, completed}` | acquire checkpoint lease; loop batches via `processNoShowBatch` until none left or limit; release lease; derive no cutoff from `now - grace` | `SCAN_ALREADY_RUNNING`, `SCAN_CONFIG_INVALID` | Not transactional itself; each batch own TX |
| `processNoShowBatch(clinicId, cursor, batchSize, cutoff)` | checkpoint cursor `(lastEndTime,lastId)`, `batchSize` (1..`max`) | `BatchResult{marked, skipped, nextCursor, hasMore}` | select eligible rows via index 1 (`FOR UPDATE SKIP LOCKED`); re-verify §4.1 per row under lock; mark `NO_SHOW`, set `noShowTimestamp=now`, create RecoveryRecord(PENDING), `recoveryStatus=PENDING`, outbox+audit; advance checkpoint **in same TX**; version conflicts → skip row (counted) | `BATCH_SIZE_INVALID`, `STALE_STATE` (per row, non-fatal) | **One TX per batch**; commit includes rows, outbox, audit, checkpoint |
| `countRecentNoShows(clinicId, patientId, asOf)` | ids, UTC instant | `int` | count `NO_SHOW` in §4.2 window via index 2; includes current | `PATIENT_NOT_FOUND` | read-only TX |
| `determineChronicNoShow(clinicId, patientId, currentAppointmentId)` | ids | `ChronicResult{chronic, count, windowStart, windowEnd}` | `count ≥ 3` (threshold configurable [OPEN Q6]); current appointment must be a NO_SHOW | `APPOINTMENT_NOT_FOUND`, `FORBIDDEN_CLINIC` | read-only TX |
| `initiateRecoveryOutreach(appointmentId)` | id | `OutreachResult{status, channel}` | require `recoveryStatus=PENDING`; check consent for preferred channel, else `SKIPPED_NO_CONSENT` and no send; request priority slot; call SMS/push gateway **after** committing a QUEUED row and outbox event (no network call inside the DB TX); on success set `recoveryOutreachTimestamp`, `OUTREACHED`; retry limited, with backoff; idempotency key per attempt | `CONSENT_REQUIRED`, `RECOVERY_NOT_ELIGIBLE`, `PROVIDER_UNAVAILABLE` | TX-1 persist QUEUED+outbox; gateway call outside TX; TX-2 persist result |
| `escalateCareGap(clinicId, patientId, triggerAppointmentId)` | ids | `CareGapAlert` | only if chronic; create once per (trigger, type); notify care coordinator via outbox | `ALREADY_ESCALATED` (idempotent, returns existing), `COORDINATOR_UNAVAILABLE` (alert persisted `DELIVERY_FAILED`, retried) | one TX (alert + outbox + audit) |
| `processAppointmentBooking(event)` | `{eventId, newAppointmentId, patientId, clinicId, originalNoShowId?}` | `RecoveryStatusView` | find the patient's open recovery (PENDING/OUTREACHED) in window [OPEN Q12 multiple open]; same-patient check; link `rebookedAppointmentId`; `REBOOKED`; ignore duplicate eventId | `REBOOK_PATIENT_MISMATCH`, `RECOVERY_WINDOW_CLOSED`, `DUPLICATE_EVENT` (no-op success) | one TX |
| `processAppointmentAttendance(event)` | `{eventId, appointmentId, attendedAt}` | `RecoveryStatusView` | mark rebooked appointment ATTENDED; if it is linked and `attendedAt ≤ windowEnd` → original `RECOVERED`, `recoveryStatus=ATTENDED`; if attendance arrives for an already-NO_SHOW appointment, apply §10.3 | `APPOINTMENT_NOT_FOUND`, `DUPLICATE_EVENT` (no-op), `RECOVERY_WINDOW_CLOSED` (attended late; not success) | one TX |
| `expireRecoveries(clinicId, now, batchSize)` | clinic, UTC now | `ExpireSummary{expired}` | records with status in (PENDING,OUTREACHED,REBOOKED) and `windowEnd < now` (REBOOKED expires only if rebooked appt not attended by windowEnd); idempotent; per-batch TX | `BATCH_SIZE_INVALID` | one TX per batch |
| `getAppointmentRecoveryStatus(callerContext, appointmentId)` | token context, id | `RecoveryStatusView` | load by `(id, clinicId)`; check owner/assigned clinician; audit read | `APPOINTMENT_NOT_FOUND` (404 only after authorization within clinic), `FORBIDDEN` | read-only TX; audit emitted |
| `getNoShowAnalytics(callerContext, from, to, limit, cursor)` | admin context, UTC range ≤ 366 d [PROPOSED], `limit`, `cursor` | `AnalyticsPage{items, nextCursor, hasMore}` | aggregate counts per day (and provider if approved); keyset on `(day, id)`; no PHI/patient identifiers | `INVALID_CURSOR`, `INVALID_LIMIT`, `INVALID_DATE_RANGE`, `FORBIDDEN` | read-only TX |

## 8. API
All endpoints: `Authorization: Bearer <JWT>`; JSON; DTOs only (never entities); request DTOs reject unknown fields
(`FAIL_ON_UNKNOWN_PROPERTIES=true`); clinic scope from token; every call audited (including denied).

### 8.1 `POST /scan/no-shows` — roles ADMIN, SCHEDULER; scope `scan:run`
Request (whitelist; clinic is **not** accepted):
```json
{ "batchSize": 200, "maxBatches": 50 }
```
Rules: `batchSize` 1..`max.batch-size` (config, [PROPOSED] 500, default 100); `maxBatches` 1..1000 optional.
Response `202 Accepted` (or `200` if synchronous):
```json
{ "scanRunId": "5c1f0000-0000-4000-8000-000000000001", "status": "RUNNING|COMPLETED",
  "scanned": 200, "marked": 12, "skipped": 1, "hasMore": true }
```
Errors: 400 `VALIDATION_ERROR`, 401, 403, 409 `SCAN_ALREADY_RUNNING`.

### 8.2 `GET /appointments/{id}/recovery` — owner patient or authorized clinician; scope `recovery:read`
Response `200`:
```json
{ "appointmentId": "a1000000-0000-4000-8000-000000000002", "status": "NO_SHOW",
  "recoveryStatus": "REBOOKED", "noShowTimestamp": "2026-03-10T15:30:00Z",
  "recoveryOutreachTimestamp": "2026-03-10T16:00:00Z",
  "rebookedAppointmentId": "a1000000-0000-4000-8000-000000000003",
  "recoveryWindowEnd": "2026-03-17T15:30:00Z" }
```
Contains no names, phone numbers or clinical data. BOLA: appointment is looked up by `(id, clinic_id)`; then the
caller must be the patient owner or the assigned clinician; otherwise 403 `FORBIDDEN_RESOURCE`. Appointment in another
clinic → 403 `FORBIDDEN_CLINIC` (never 200/empty; do not reveal existence) **[OPEN Q13: 403 vs 404 for non-existent]**.

### 8.3 `GET /analytics/no-shows?from=&to=&limit=&cursor=` — ADMIN, scope `analytics:read`
`limit` 1..100 (default 25); `from`/`to` ISO-8601 UTC. Response:
```json
{ "items": [ { "date": "2026-03-10", "noShows": 14, "outreached": 9, "rebooked": 5, "recovered": 3,
               "expired": 2, "recoveryRate": 0.214 } ],
  "nextCursor": "opaque-signed-token", "hasMore": true }
```
Keyset order: `(date ASC, id ASC)` where `id` is the deterministic per-day bucket tiebreaker; cursor is an opaque
HMAC-signed, clinic-bound token encoding the last key; validated (tamper → 400 `INVALID_CURSOR`); no offset/page/skip.
Recovery rate = recovered ÷ no-shows in the day's cohort (rule §4.3); small-cell suppression **[OPEN Q14]**.

### 8.4 Authentication/authorization errors
`401`: `{ "code": "AUTH_TOKEN_INVALID|AUTH_TOKEN_EXPIRED|AUTH_TOKEN_NOT_YET_VALID|AUTH_CLAIMS_MISSING", "message": "Authentication failed", "correlationId": "..." }`.
`403`: `{ "code": "FORBIDDEN_ROLE|FORBIDDEN_SCOPE|FORBIDDEN_CLINIC|FORBIDDEN_RESOURCE", ... }`.
### 8.5 Error catalog
`VALIDATION_ERROR`(400), `INVALID_CURSOR`(400), `INVALID_LIMIT`(400), `INVALID_DATE_RANGE`(400),
`APPOINTMENT_NOT_FOUND`(404, post-authorization), `SCAN_ALREADY_RUNNING`(409), `STALE_STATE`(409, optimistic lock),
`CONSENT_REQUIRED`, `RECOVERY_NOT_ELIGIBLE`, `RECOVERY_WINDOW_CLOSED`, `REBOOK_PATIENT_MISMATCH`(422),
`PROVIDER_UNAVAILABLE`(503), `INTERNAL_ERROR`(500). Bodies never contain stack traces, SQL, tokens or PHI.

## 9. Batch processing
- **batchSize:** configurable (`mediconnect.scan.batch-size`, default 100, min 1, max 500 [PROPOSED]); out-of-range fails fast.
- **Per-batch commit:** each batch is an independent TX; failure rolls back only that batch.
- **Durable checkpoint:** `(lastEndTime, lastAppointmentId)` committed **atomically with** the batch effects; a crash
  cannot advance the cursor without the effects, or the reverse.
- **Restart:** a new run resumes from the checkpoint; a completed full pass resets the cursor to null for the next
  scheduled run (new `scanRunId`), because rows eligible later (end time passes) sit before the cursor — see §9.2.
- **Idempotency:** unique `recovery_record.appointment_id`, outbox `idempotency_key`; status re-checked under lock so
  reprocessing a marked row is a no-op; notifications use outbox keys so retries cannot duplicate sends.
- **Concurrency:** lease on `scan_checkpoint` (`leaseExpiresAt`, heartbeat); a second runner gets 409
  `SCAN_ALREADY_RUNNING`; row-level `FOR UPDATE SKIP LOCKED` allows safe parallel workers [OPEN Q15].
- **Mid-scan changes:** row cancelled/attended/rescheduled between select and update → re-check under lock and skip
  (counted as `skipped`); `scheduledEndTime` moved later → no longer eligible; moved earlier behind the cursor → picked
  up by the next full pass; optimistic `version` conflict → skip and retry next pass; deleted patient → skip, record audit.
- **9.2 Catch-up pass:** every run begins with a bounded "behind-cursor" check (`end_time ≤ cutoff`, status SCHEDULED,
  `end_time < lastEndTime`) so no eligible row is permanently skipped.
- **Failure:** a batch failure leaves the checkpoint at the last committed batch, increments `failedCount`, and stops
  the run with `FAILED` after N consecutive failures [PROPOSED 3]; alert to ops without PHI.

## 10. Time, DST, duplicates, races
1. **UTC boundaries:** all comparisons, storage and API timestamps are UTC (`Instant`, ISO-8601 `Z`); `now` comes from an
   injected `Clock`. Window comparisons: no-show cutoff `end ≤ cutoff` (inclusive); 90-day window inclusive both ends;
   7-day window `attendedAt ≤ windowEnd` inclusive; analytics `from` inclusive, `to` exclusive.
2. **Timezone/DST:** appointment times are absolute UTC instants; clinic timezone (`clinic.timeZone`, IANA id) is used
   only for display and analytics day bucketing. Windows of "7 days" and "90 days" are computed as elapsed-duration
   (7×24 h; 90×24 h) in UTC, not calendar days, so DST shifts do not alter them [OPEN Q3/Q6: confirm]. Ambiguous/skipped
   local times at DST changes must be resolved when appointments are created, not here.
3. **Delayed attendance:** attendance recorded after the no-show mark must be honoured. Rule [PROPOSED]: if attendance for an
   original NO_SHOW arrives within `lateAttendanceTolerance` [OPEN Q2/Q11], revert to ATTENDED, cancel pending recovery,
   emit corrective audit/outbox events; otherwise record an audit exception and leave NO_SHOW. Attendance on a rebooked
   appointment after `windowEnd` → not recovered.
4. **Duplicate events:** booking/attendance events carry `eventId`; processed-event dedupe (unique key) makes replays
   no-ops; out-of-order events (attendance before booking link) are parked and retried a bounded number of times.
5. **Provider failures:** SMS/push/scheduling/coordinator errors never roll back the no-show mark; they leave QUEUED/FAILED
   rows retried with exponential backoff, max attempts [PROPOSED 5], circuit breaker; permanent failure sets
   `FAILED` and surfaces to staff; no PHI in failure logs.
6. **Race conditions:** (a) scan vs. late attendance — row lock + status re-check + `version`; (b) booking vs.
   expiry — both lock the RecoveryRecord; whichever commits first wins and the other re-evaluates; (c) two outreach
   workers — unique `idempotencyKey`; (d) concurrent booking of the same priority slot — scheduling interface must be
   atomic; failure → `PROVIDER_UNAVAILABLE`, no partial link.

## 11. External interfaces (ports; mocked in tests; no real calls)
| Port | Methods | Notes |
|---|---|---|
| `SmsGateway` | `send(idempotencyKey, toEncryptedRef, templateId, params) → providerMessageRef` | consent-checked by caller; no PHI in templateId/params beyond approved placeholders |
| `PushGateway` | `send(idempotencyKey, tokenRef, templateId, params)` | same |
| `SchedulingService` | `reservePrioritySlot(clinicId, patientId, providerId?, windowEnd) → slotRef`, `releaseSlot` | priority policy [OPEN Q5] |
| `AuditSink` | `record(AuditEvent)` | **fail-closed** — if audit cannot be persisted, the protected operation fails and is not reported successful |
| `CareCoordinatorService` | `notifyCareGap(alertId, clinicId, patientRef)` | minimum necessary data |
Adapter timeouts: connect ≤ 2 s, read ≤ 5 s [PROPOSED]; failures mapped to `PROVIDER_UNAVAILABLE`.

## 12. Consent, PHI, audit, retention
### 12.1 PHI handling
Classification in §5. Minimum necessary in responses; no PHI/patient/appointment IDs in operational logs (use opaque
correlation IDs); DTOs never expose entities; sensitive fields encrypted at rest, keys held in an external KMS; TLS
for DB and all interfaces; test data synthetic only.
### 12.2 Consent
Outreach requires `GRANTED` for the specific channel at send time (re-checked immediately before send, not only at
scheduling). `UNKNOWN` or `REVOKED` → no outreach, outreach row `SKIPPED_NO_CONSENT`, audited. Consent legal basis,
exceptions (e.g., emergency or care-coordinator contact) and revocation latency are **not defined** [OPEN Q16].
### 12.3 Audit (clinical)
Events for every read and state change: no-show marked, recovery read (allowed/denied), outreach queued/sent/failed/
skipped, rebook linked, attendance applied, recovery expired, care gap raised, analytics read, scan started/finished.
Audit is written in the same TX as the state change; audit failure aborts the operation (fail closed). Audit rows
contain no PHI, are append-only, and are readable only by an audit role.
### 12.4 Retention
Retention periods for appointments, recovery data, outreach logs, audit, outbox (purge after published + N days) and
soft-deleted patients **[OPEN Q4b]**. Patient deletion is **soft** (`deletedAt`); normal reads/scans exclude deleted
patients; hard purge only through an approved retention process.

## 13. Architecture and testability
Layers: controller → service → repository → entity. Constructor injection; injected `Clock`; ports for all external
systems; services have no HTTP types; repositories use Spring Data/JPQL with bound parameters (native SQL only for
`FOR UPDATE SKIP LOCKED` and keyset row-value comparison, parameterized and reviewed). Packages: `patients`,
`appointments`, `recovery`(new, to be approved), `audit`, `security`, `common`.

## 14. Acceptance criteria (measurable)
| # | Criterion | Verification |
|---|---|---|
| AC1 | Ended/scheduled/no-attendance/not-validly-cancelled appointments are marked NO_SHOW; cancelled, attended, not-ended are never | unit tests over a rule table (≥12 cases incl. boundary `end == cutoff`) |
| AC2 | 3rd no-show within 90 days (inclusive) is chronic; 2 is not; day 91 excluded | boundary tests: day 89/90/91 |
| AC3 | Outreach is never sent without channel consent | test: UNKNOWN/REVOKED/GRANTED, gateway mock `never()` |
| AC4 | Recovery successful only if rebooked same-patient appointment attended ≤7 days; rebook-only, outreach-only, late attendance → not recovered | tests incl. exactly 7 days and +1 s |
| AC5 | Different-patient rebooking rejected `REBOOK_PATIENT_MISMATCH` | test |
| AC6 | Rerunning a scan over the same data creates 0 duplicate records/outbox/outreach | integration test, counts unchanged |
| AC7 | Kill mid-scan after batch k → restart resumes at k+1, no loss, no duplicates | integration test with injected failure |
| AC8 | Batch size outside 1..max rejected; each batch commits independently | tests |
| AC9 | Two concurrent scans: exactly one runs, other gets 409 | concurrency test |
| AC10 | Appointment cancelled/attended mid-scan is skipped | test with interleaved update |
| AC11 | `GET /appointments/{id}/recovery`: other-clinic and non-owner callers get 403; owner/assigned clinician 200 | MockMvc matrix |
| AC12 | JWT: `alg:none`, HS256, bad signature, wrong iss/aud, expired, future `nbf`/`iat`, missing `clinic_id`/`role`/`scope` → 401; wrong role/scope → 403 | security tests |
| AC13 | Unknown/protected fields in `POST /scan/no-shows` rejected 400 | test |
| AC14 | Analytics: limit bounds enforced; pages are stable and disjoint; `nextCursor`/`hasMore` correct; tampered cursor → 400; no offset | pagination test ≥3 pages with ties |
| AC15 | Every operation emits one audit event; audit failure → operation fails, not 2xx | tests with failing AuditSink |
| AC16 | Indexes 1 and 2 exist identically in JPA metadata and Flyway DB; EXPLAIN uses them | schema test + query-plan check |
| AC17 | Flyway migrates an empty PostgreSQL DB and Hibernate `validate` passes | Testcontainers integration test |
| AC18 | Stale write (two updates, same version) → one wins, other `STALE_STATE` | test |
| AC19 | No PHI in logs, errors, outbox payloads or audit rows | log/payload assertion tests |
| AC20 | DST test: windows computed identically across spring-forward/fall-back for a clinic in a DST zone | clock-based test |
| AC21 | Service-layer line coverage ≥ 80%, measured with JaCoCo and reported with the command used | `mvn verify` report |
| AC22 | PHI columns are not plaintext in the DB | integration test reading raw column |

## 15. Assessment Section B traceability checklist
(The assessment brief's Section B was not supplied in the repo; this table maps every item named in the request.)
| Required item | Where |
|---|---|
| Objective and workflow | §1, §3 |
| 8 entities with fields/types/null/relationships/PHI | §5.1–5.8 |
| Appointment mandatory fields (incl. version) | §5.2 |
| Index 1 and Index 2 and JPA+Flyway parity | §6, AC16–17 |
| 11 service operations (inputs/outputs/rules/errors/TX) | §7 |
| 3 endpoints, DTO examples, 401/403 codes, clinic scope, audit | §8 |
| Analytics cursor, limit, `nextCursor`, `hasMore`, keyset, no offset | §8.3, AC14 |
| Batch: batchSize, per-batch commit, checkpoint, restart, idempotency, concurrency, mid-scan | §9 |
| No-show, chronic, recovery, success, expiry rules | §4 |
| UTC, duplicates, delayed attendance, provider failures, DST, races | §10 |
| External interfaces | §11 |
| Retention, PHI, consent, audit | §12 |
| Open questions | §16 |
| Acceptance criteria | §14 |

## 16. Open clinical / product questions (unapproved; require human decision)
1. **Cancellation window:** what cut-off makes a cancellation valid, and is a late cancellation a no-show?
2. **Grace period / late attendance tolerance:** minutes after end time before no-show; how long after a mark can attendance revert it?
3. **7-day window anchor:** from `noShowTimestamp`, outreach time, or rebooking time? Elapsed hours or calendar days in clinic time?
4. **Outreach content/frequency:** approved templates, languages, retry count, quiet hours (clinic-local), minimum-necessary wording. **4b. Retention periods** for all data classes including audit and soft-deleted patients.
5. **Priority slot policy:** who qualifies, how many slots, expiry of held slots, fairness, telehealth vs. in-person.
6. **Chronic definition:** confirm threshold 3, 90-day anchor, inclusive bounds; configurable?
7. Do `recovered` appointments still count as no-shows historically?
8. Is no-show history counted across clinics for the same patient?
9. Who besides the assigned provider may read recovery status (care team, front desk)? Patient access via which identity?
10. Approved encryption/key-management mechanism and field list.
11. May an appointment move NO_SHOW→ATTENDED (correction), and who may do it?
12. Behaviour if a patient has several open recoveries when booking.
13. 403 vs 404 for non-existent/foreign appointment IDs.
14. Analytics small-cell suppression and whether provider-level breakdown is allowed.
15. Is multi-worker parallel scanning required, or single-runner only?
16. Consent legal basis, emergency/care-coordination exceptions, revocation latency, channel fallback (SMS→push).
17. Source of truth for attendance (EHR check-in vs. clinician mark), and who is the clinic/provider master.
18. Should care-gap escalation also occur for recovered/expired chronic patients, and what is the coordinator SLA?

## 17. Prompt and decision log
Copilot prompts and evidence-labeled gaps are tracked in [`PROMPTS.md`](PROMPTS.md). Its Step 1 is reconstructed,
Step 2 is unrecoverable, and later specification changes cite the chronological step where available.

| Step | Spec section changed | Summary |
|------|----------------------|---------|
| 1 | All (skeleton) | Initial scaffold and empty specification; prompt wording is reconstructed, not verbatim |
| 5 | All | Full draft specification from the healthcare solution architect prompt; see PROMPTS.md for recorded prompt text and output |

## 18. Completeness validation (performed at drafting)
Checked against the request: all eight entities (§5), Appointment mandatory fields (§5.2), both mandatory indexes with
JPA+Flyway parity (§6), all eleven operations (§7), three endpoints with DTOs, codes, scope, audit (§8), cursor
pagination (§8.3), batch behaviour (§9), no-show/chronic/recovery rules (§4), UTC/DST/duplicates/delayed/races/provider
failures (§10), five interfaces (§11), retention/PHI/consent (§12), acceptance criteria (§14), open questions (§16).
**Known gaps requiring a human:** Patient module covers only a subset of §5.1; consent, retention, encryption/key
management, small-cell privacy and other **[PROPOSED]**/**[OPEN]** items remain unapproved. See
`FINDINGS-TRACEABILITY.md` for current M1–M7 and R1–R8 evidence. The codebase has evolved since this draft; this
completeness check describes the specification's coverage, not implementation status. This specification remains a draft.
