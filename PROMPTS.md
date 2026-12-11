# PROMPTS.md — Copilot Prompt and Interaction Log (evidence-labeled history)

Scope and honesty rules
- Prompt text below is copied from the messages actually submitted in this session. Nothing was reworded, except where flagged.
- Only one Copilot interface was used: **Copilot CLI agent mode** (file read/write, shell, test execution). The repository's `.github/copilot-instructions.md` was a second real feature (custom instructions); SPEC.md/REVIEW.md were used as context files. Ask, Inline Chat, completions, Edits, Code Review and sub-agents are **not recorded as used**.
- "Human corrections" means edits or decisions by a person. Most fixes below were made by the agent in-session after tests or review. The human contribution recorded is the prompts, approvals and instructions. No human code edits are recorded.
- Dates: Steps 1–16 are dated 2026-12-08; Steps 17–19 are dated 2026-12-09. Exact times were not recorded.
- Synthetic data only; no PHI or secrets.

## Numbering and evidence notes
1. **Two numbering systems appear in the project records.** The `Step` headings below are the chronological log numbering. `TOOL_STRATEGY.md` uses its own compact task numbers and starts with the Patient prompt; they are not PROMPTS step numbers. Its task 1–3 correspond to the Patient prompt (Step 3), the review attempt (Step 4) and the specification (Step 5).
2. **Step 1 is reconstructed, not verbatim.** The initial scaffold commit (`cb10e6b`, `chore: scaffold project and Copilot governance instructions`) and checked-in project files establish the task and outputs, but do not preserve the submitted prompt. The summary below is explicitly labeled as reconstructed.
3. **Step 2 is a documented gap.** The retained Patient prompt says “Page 3,” and the current log places it at Step 3. No separate Step 2 prompt, output, or commit artifact could be recovered. An evidence-based placeholder is retained so Step 3 is not silently renumbered and an invented prompt is not presented as history.
4. **The weak-to-refined comparison is retrospective, not a sequential retry.** Step 17 is a later real prompt with more constraints than Step 3, but the record does not establish that it was submitted as an immediate refinement of Step 3.
5. **Step 16's retained text begins mid-word** (“sing the exact prompts…”); its missing beginning cannot be recovered, so that entry remains marked as received.
6. Testcontainers was requested (Step 10), but Docker was not available; tests used embedded PostgreSQL (zonky), not Testcontainers.

## Technique key
Zero-shot (no examples, minimal context) · Role (“Act as …”) · Constraint (explicit don’ts and limits) · Specification-driven (work from SPEC.md and instructions) · Iterative (review → approve → fix) · Adversarial (prompt to attack the code) · Verification-gated (must compile/run tests and report).

---

### Step 1 — Project skeleton
- **Date/time:** 2026-12-08
- **Prompt reconstruction (not verbatim; source evidence: commit `cb10e6b`, `pom.xml`, `README.md`, and repository scaffold):**
  ```text
  Retained fragment: “Act as a Senior Java Software Engineer and Solution Architect.”
  Reconstructed summary, not submitted wording: initialize mediconnect-backend as a Java 21/Spring Boot 3.x Maven
  project using PostgreSQL, Spring Data JPA, Spring Security, Bean Validation, Flyway, JUnit 5, Mockito and MockMvc.
  Create the project scaffold, package paths, build configuration, README and Copilot governance instructions. Do not
  add business behavior or patient data. Verify the scaffold with a Maven compile.
  ```
- **Feature:** Copilot CLI agent mode
- **Technique:** Role + constraint + verification-gated
- **Rationale:** a multi-file scaffold needs file creation and a build run.
- **Intended output:** compiling skeleton with no business logic.
- **Actual result:** skeleton, `pom.xml`, `SPEC.md`, `README.md`, `.gitignore`, `PROMPTS.md`, `.github/copilot-instructions.md`, and package placeholders.
- **Files changed:** files in the initial scaffold commit `cb10e6b`; the original file-by-file prompt record is unavailable.
- **Issues / human corrections:** none recorded. The build result was not captured in this record.
- **Verification evidence:** commit `cb10e6b` and the checked-in scaffold establish the project setup. The original prompt wording and actual compile result are not retained.

---

### Step 2 — Prompt record unavailable
- **Date/time:** not recoverable
- **Prompt text:** unavailable. No verbatim or reliable paraphrase can be reconstructed from repository artifacts.
- **Evidence checked:** commit history, current and committed `PROMPTS.md`, `TOOL_STRATEGY.md`, `REVIEW.md`, and project documentation. The adjacent retained Patient prompt is explicitly labeled “Page 3,” but no independent Step 2 instruction, output, or file change is attributable with confidence.
- **Actual result / files changed:** unknown; no result or file change is attributed to this missing entry.
- **Issues / human corrections:** historical prompt gap; left unresolved rather than inventing content.
- **Verification evidence:** the missing Step 2 is explicitly represented here; Step 3 remains Step 3 as labeled by the surviving guide reference.

---

### Step 3 — Patient model and service (guide Page 3; low-effort prompt, preserved exactly)
- **Feature:** agent mode, with repository custom instructions loaded
- **Technique:** Zero-shot, minimal-context (deliberately low effort, per the guide: "Use this prompt EXACTLY, alone, without modifications")
- **Exact prompt:**
  ```text
  Generate a Patient model and a Patient service with create, update, get-by-id, and
  delete functions. Use a database.
  MediConnect | GitHub Copilot execution guide Page 3
  Expected output: Save the untouched model and service in src/main/java/com/mediconnect/patients/.
  Verification: Use this prompt EXACTLY, alone, without modifications. Save original output; do not repair it yet.
  Record it in PROMPTS.md.
  ```
- **Rationale:** a baseline that shows what an unconstrained prompt yields.
- **Intended output:** untouched Patient model and service in `patients/`.
- **Actual result:** **no code was generated.** The agent declined, because SPEC.md was not approved and `copilot-instructions.md` forbids feature code before that.
- **Files changed:** none (only the prompt record).
- **Issues:** the baseline expected by the guide (the unsafe-by-default output) does **not exist**, so no "original unsafe output" can be shown. I will not fabricate one.
- **Human corrections:** none.
- **Verification evidence:** no files were added to `patients/` in response to this prompt. A Patient module was implemented later under the separate Step 17 request; the Step 17 record and current partial-control status are documented below and in `REVIEW.md`.

---

### Step 4 — Independent security review of the patients package (REVIEW.md)
- **Feature:** agent mode (read-only analysis)
- **Technique:** Role + constraint + adversarial checklist ("Do not invent findings")
- **Exact prompt:**
  ```text
  Act as an independent Java healthcare application security reviewer.
  Inspect the actual unreviewed src/main/java/com/mediconnect/patients/
  files and related security/configuration/database dependencies.
  Create REVIEW.md; DO NOT modify code.
  For EACH confirmed finding record ID, exact file/line, severity
  (Critical/High/Medium/Low), technical issue, healthcare impact,
  detection method, Copilot assistance, human judgment, recommended
  fix and regression test. Distinguish confirmed vulnerabilities,
  missing controls and unverified risks. Do not invent findings.
  Check JWT RS256 pinning, alg:none, signature, issuer/audience,
  exp/iat/nbf and clinic_id/role/scope; if middleware is absent,
  record missing control rather than a fictional code defect.
  Check DTO whitelisting/mass assignment, BOLA on get/update/delete,
  cross-clinic access, encryption at rest, PHI in logs/responses,
  clinical audit events, soft versus hard deletion, validation,
  transactions, concurrency, raw database access, architecture and
  testability.
  Sections: executive summary, scope, severity findings table,
  detailed findings, priorities, recommended tests, residual risks,
  and mandatory closing section exactly named:
  Issues Copilot Introduced That Required Human Judgment.
  Explain actual AI mistakes that required healthcare/security
  engineering judgment. Summarize severity totals. No code edits.
  Expected output: REVIEW.md with evidence-based findings and severity ratings.
  Verification: Check actual file locations and closing section; avoid generic fabricated findings.
  ```
- **Rationale:** a review needs the whole code base, not one file.
- **Intended output:** REVIEW.md of the Patient module.
- **Actual result:** there were no Patient files to review. The review was drafted in memory only, and the file-create tool was unavailable, so **REVIEW.md was not written at this step.**
- **Files changed:** none.
- **Issues:** target absent. The "Issues Copilot Introduced…" closing section is not satisfied by the REVIEW.md that exists now, which holds the later whole-codebase review and remediation status (see Steps 11–12).
- **Human corrections:** none.
- **Verification evidence:** none. This step produced no artefact.

---

### Step 5 — SPEC.md before any feature code
- **Feature:** agent mode + custom instructions + REVIEW.md as context
- **Technique:** Role + specification-driven + constraint ("Do not invent approved policy")
- **Exact prompt:**
  ```text
  Act as a senior healthcare solution architect. Create SPEC.md
  BEFORE writing Missed Appointment Recovery feature code. Read
  copilot-instructions.md, REVIEW.md and the Patient module.
  Include: clinical/business objective and workflow; detailed entity
  fields/types/nullable constraints/relationships/PHI classification
  for Patient, Appointment, RecoveryRecord, RecoveryOutreach,
  CareGapAlert, AuditEvent, ScanCheckpoint and OutboxEvent.
  Appointment must include patientId, providerId, clinicId,
  scheduledStartTime, scheduledEndTime, appointmentType (in-person/
  telehealth), status (scheduled/attended/no-show/cancelled/recovered),
  noShowTimestamp, recoveryOutreachTimestamp, rebookedAppointmentId,
  recoveryStatus (pending/outreached/rebooked/attended/expired), version.
  Declare >=2 indexes with columns, type and supported query:
  (1) composite B-tree clinic/status/endTime/id for eligible scans;
  (2) composite B-tree clinic/patient/status/date for 90-day history.
  Require matching JPA declarations and Flyway migrations.
  For detectNoShows, processNoShowBatch, countRecentNoShows,
  determineChronicNoShow, initiateRecoveryOutreach, escalateCareGap,
  processAppointmentBooking, processAppointmentAttendance,
  expireRecoveries, getAppointmentRecoveryStatus, getNoShowAnalytics:
  specify inputs, outputs, rules, errors and transaction boundaries.
  Specify POST /scan/no-shows (admin/scheduler), GET /appointments/
  {id}/recovery (owner/authorized clinician with BOLA), GET /analytics/
  no-shows (admin); request/response DTO examples, coded 401/403,
  clinic scope and audit. Analytics cursor/limit -> nextCursor/
  hasMore, stable keyset ordering, no offset. Batch configurable
  batchSize, per-batch commit, durable checkpoint, restart, idempotency,
  concurrency and records changing mid-scan.
  No-show: ended, still scheduled, no attendance, not validly
  cancelled; >=3 no-shows in 90 days including current is chronic.
  Recovery: consent-gated SMS/push, priority slot, same-patient
  rebooking, successful ONLY if attended within 7 days, expiration.
  Specify UTC boundaries, duplicate events, delayed attendance,
  provider failures, timezone/DST and race conditions. External SMS,
  push, scheduling, audit and care-coordinator interfaces; retention,
  PHI, consent and open clinical/product questions (cancellation
  window, grace, outreach content, retention, priority policy).
  Add measurable acceptance criteria. Do not invent approved policy.
  Do not implement code. Validate completeness before stopping.
  Expected output: SPEC.md with detailed data, service, API, indexes and clinical rules.
  Verification: Check every assessment Section B item before coding.
  ```
- **Rationale:** the guide requires the design to be written first. The long list forces the agent to cover each item.
- **Intended output:** a complete SPEC.md.
- **Actual result:** ~450-line, 18-section SPEC.md: 8 entities, 2 mandatory indexes, 11 operations, 3 endpoints, batch/UTC/DST rules, 22 acceptance criteria, 18 open questions with `[PROPOSED]`/`[OPEN]` markers.
- **Files changed:** `SPEC.md`.
- **Issues:** **SPEC.md has not been approved by a human.** Q4, Q9, Q14 and Q16 are still open. Later, the REST layer used the single code `ACCESS_DENIED` for every 403 (and added `AUTH_TOKEN_MISSING`), which differs from the SPEC's `FORBIDDEN_*` codes. SPEC.md has not been updated.
- **Human corrections:** none recorded.
- **Verification evidence:** the agent's own completeness check only. The user's Section B check is still pending.

---

### Step 6 — Persistence layer
- **Feature:** agent mode + SPEC.md + custom instructions
- **Technique:** Role + specification-driven + constraint + verification-gated
- **Exact prompt:**
  ```text
  Act as a senior Spring Boot developer. Implement only persistence
  for appointments using SPEC.md and copilot-instructions.md.
  Create Appointment, RecoveryRecord, RecoveryOutreach, CareGapAlert,
  ScanCheckpoint, OutboxEvent entities, enums, JPA repositories and
  Flyway migrations. Use UUIDs where appropriate, Instant timestamps,
  @Version optimistic concurrency, integrity and uniqueness constraints.
  Include all required appointment and recovery fields exactly.
  Implement clinic-scoped repository queries for eligible no-show
  keyset batches, patient 90-day history, open/expired recoveries,
  analytics cursor pagination, checkpoints and pending outbox events.
  Use stable cursor order; never offset pagination. Declare the two
  SPEC.md composite indexes in ORM metadata and migrations; explain
  query/index alignment. Avoid unrestricted ID fetches in controllers,
  unsafe raw SQL and PHI in logs. Ensure unique idempotency keys for
  outreach/recovery events and transaction-safe checkpoint handling.
  Do not write services or controllers yet. Compile, check migration/
  entity consistency, list created files and unresolved problems.
  Expected output: Entities, repositories, enums, migrations.
  Verification: Run mvn clean compile; compare indexes to SPEC.md.
  ```
- **Rationale:** persistence first, so later services rest on a verified schema.
- **Intended output:** entities, enums, repositories, V1–V4 migrations.
- **Actual result:** created; compile OK; migrations, Hibernate `validate` and both SPEC indexes were checked against embedded PostgreSQL.
- **Files changed:** `appointments/*`, `recovery/*` entities, enums, repositories, `db/migration/V1–V4`.
- **Issues:** appointment repositories extend `Repository`, not `JpaRepository`, so no unscoped `findById` exists. This was a deliberate BOLA defence (a design choice, not a defect). Later review found that foreign keys are not composite `(clinic_id, id)` (M7, open).
- **Human corrections:** none recorded.
- **Verification evidence:** `mvn clean compile` success and the migration/index check, as reported at that time. The final suite re-run is in Step 12.

---

### Step 7 — NoShowDetectionService
- **Feature:** agent mode
- **Technique:** Role + constraint-heavy (no offset, no network in transactions) + verification-gated
- **Exact prompt:**
  ```text
  Act as a senior engineer for reliable healthcare batch systems.
  Implement NoShowDetectionService from SPEC.md.
  Select ended SCHEDULED appointments with no confirmed attendance
  and no valid cancellation using composite-index keyset queries.
  Set NO_SHOW, noShowTimestamp and recoveryStatus=PENDING; count
  no-shows in rolling 90 days including current; >=3 is chronic;
  create recovery-outreach intent and care-gap alert; audit changes.
  Accept configurable bounded batchSize; commit each batch in its
  OWN transaction, atomically persist checkpoint with batch results,
  restart after last successful cursor, handle later batch failures,
  concurrent scans, changed records, optimistic-lock conflicts and
  idempotent retries. NEVER use offset pagination. Do not call external
  providers inside transactions: write transactional outbox events.
  Use injected Clock and UTC comparisons; treat delayed attendance
  carefully; do not invent cancellation policy. Clinical audit events
  have actor, timestamp and correlation ID but no PHI in ordinary logs.
  Provide service interfaces, implementation, exceptions, checkpoint
  and transaction logic. Explain transaction boundaries, recovery,
  concurrency and duplicate prevention. Compile and report results.
  Do not implement REST controllers yet.
  Expected output: No-show service, checkpoint and outbox integration.
  Verification: Confirm independent commits, restart, cancellation exclusion and chronic threshold.
  ```
- **Rationale:** the reliability rules are the main risk, so each one is stated explicitly.
- **Intended output:** the service, checkpoint and outbox writes.
- **Actual result:** V5 audit migration, `Clock` bean, scan properties, `NoShowDetectionServiceImpl`, and 12 integration tests, all passing at that time.
- **Files changed:** `recovery/NoShowDetectionServiceImpl` and related classes, `V5`, config, test class `NoShowDetectionIntegrationTest`.
- **Issues:** the restart catch-up query was not wired in, and it did not exclude attended/cancelled rows (found in Step 11 as **D1**, fixed in Step 12). The 12 tests had not caught it.
- **Human corrections:** none recorded.
- **Verification evidence:** 12 integration tests passed (as reported then). They cover independent commits, restart, cancellation exclusion and the chronic threshold.

---

### Step 8 — Recovery tracking and outreach
- **Feature:** agent mode
- **Technique:** Role + constraint + specification-driven
- **Exact prompt:**
  ```text
  Act as senior healthcare backend engineer. Implement recovery
  tracking and outreach using SPEC.md and existing no-show service.
  On no-show: verify outreach consent, request provider priority slot,
  prepare minimal-PHI approved SMS/push message, persist outbox event,
  record delivery outcome and transition to OUTREACHED per spec.
  Provide mock/local adapters for SMS, push, scheduling, clinical audit
  and care coordinator where real credentials are unavailable.
  On booking event: find eligible open no-show, verify SAME patient ID,
  clinic scope and recovery window; link rebookedAppointmentId,
  set REBOOKED, prevent duplicate associations and BOLA bypass.
  On attendance event: verify linked booking and same patient; mark
  ATTENDED and original RECOVERED only if attendance confirmed within
  7 days of no-show. Booking alone is NOT success. Expire unresolved
  recoveries after the 7-day window, respecting exact boundary rules.
  For >=3 no-shows in 90 days create deduplicated care gap alert to
  authorized care coordinator.
  Handle duplicates, out-of-order events, bounded retries, notification
  failures and idempotency with outbox; never network-call inside DB
  transactions. Audit transitions, enforce consent and clinic scope,
  keep PHI out of operational logs. Inject Clock and dependencies.
  Explain state machine, boundaries, failure behavior and mocks;
  compile and report gaps. No REST controllers yet.
  Expected output: Recovery service, expiration, booking/attendance handlers and integrations.
  Verification: Verify attendance required for success and consent for outreach.
  ```
- **Rationale:** the success rule ("booking alone is not success") and consent must be enforced in code.
- **Intended output:** recovery, outreach and care-gap services plus mock adapters.
- **Actual result:** V6, ports with local mock adapters, outreach, care-gap escalation, tracking service, `OutboxDispatcher` and handlers, and a 30-test `RecoveryFlowIntegrationTest`.
- **Files changed:** `recovery/*`, `integration/*`, `V6`, tests.
- **Issues:** the local adapters are **test doubles, not production integrations**; nothing schedules the dispatcher or expiry (only tests call them). The expiry and booking paths had lock-order and blocking problems (**D5**). One outreach log line contained the appointment id (**D4**). Both were found in Step 11.
- **Human corrections:** none recorded.
- **Verification evidence:** 30 tests passed at that time. They cover attendance-required success and the consent check. (The class has since grown to 33.)

---

### Step 9 — Secure REST layer (security-constrained prompt)
- **Feature:** agent mode + custom instructions
- **Technique:** Role + constraint + verification-gated; **security-constrained**
- **Exact prompt:**
  ```text
  Act as senior Spring Security REST engineer. Implement:
  POST /scan/no-shows: admin/scheduler only, validated batchSize and
  restart parameters, structured result, audit; patient/non-admin ->
  403 ACCESS_DENIED.
  GET /appointments/{id}/recovery: valid JWT, owner or explicitly
  authorized clinician in assigned clinic, resource-level BOLA check;
  unauthorized -> 403, minimal PHI response, audit access.
  GET /analytics/no-shows: admin only, clinic-scoped date range,
  cursor/limit keyset pagination -> nextCursor/hasMore, privacy-safe
  aggregates; patient/non-admin -> 403 ACCESS_DENIED.
  Verify or implement RS256-only JWT validation: reject alg:none and
  other algorithms; verify trusted key, signature, issuer, audience,
  exp, iat, nbf, clinic_id, role and scope. Invalid auth -> coded 401;
  insufficient permission -> coded 403. Never trust client clinic ID.
  Use explicit whitelisted request/response DTOs, reject unknown fields,
  never entity-bind JSON. Safe centralized errors: code, message,
  correlation ID, timestamp; no stack traces/PHI. Test or demonstrate
  patient A vs B, clinic A vs B, unauthorized scan and analytics,
  expired and malformed tokens. Compile, list routes and synthetic
  request/response examples; report remaining gaps.
  Expected output: Secure controllers, DTOs, authorization and errors.
  Verification: Check actual 401 vs 403 behavior and resource ownership.
  Suggested commit: feat: implement missed appointment recovery system
  ```
- **Rationale:** security behaviour must be proven by running requests, so the prompt requires tests of 401 vs 403 and ownership.
- **Intended output:** controllers, DTOs, RS256 validation, coded errors, analytics service.
- **Actual result:** RS256-only validation (one trusted key; `exp`, `iat`, `nbf`, `iss`, `aud`, `sub`, `clinic_id`, `role`, `scope` required), route rules, coded 401/403, whitelisted DTOs, central `ApiExceptionHandler`, and an HMAC keyset cursor for analytics. 59 tests passed after the fix below.
- **Files changed:** `security/*`, `api/*`, `analytics/*`, `ApiSecurityIntegrationTest`, `pom.xml` (oauth2-resource-server).
- **Issues:** the "missing iat" test **failed first**, because Spring silently defaults a missing `iat`. The agent's first fix parsed raw claims before signature verification (it became **D3**). Every 403 uses `ACCESS_DENIED` (SPEC difference, see Step 5).
- **Human corrections:** none recorded; the in-session fix was made by the agent.
- **Verification evidence:** 59 tests passed then. Tests cover patient A vs B, clinic A vs B, unauthorized scan and analytics, and expired/malformed tokens, with the 401/403 code asserted.

---

### Step 10 — Test suite
- **Feature:** agent mode
- **Technique:** Role + constraint + verification-gated ("Never claim unexecuted tests passed")
- **Exact prompt:**
  ```text
  Act as senior Java test engineer. Create JUnit 5, Mockito,
  MockMvc and appropriate PostgreSQL Testcontainers tests based on
  SPEC.md and real implementation. Use synthetic data, injected Clock,
  mock external SMS/push/scheduling/audit, no real network calls.
  Required eight cases: (1) ended scheduled no-attendance -> no-show;
  (2) valid cancellation -> never no-show; (3) third no-show in 90
  days -> chronic; (4) rebook AND attend within 7 days -> attended;
  (5) unresolved after 7 days -> expired; (6) chronic -> care gap alert;
  (7) patient A GET patient B recovery -> 403; (8) patient-role scan
  POST -> 403 with machine-readable code.
  Add security tests: alg:none and wrong algorithm, expired/missing
  exp, invalid iat/nbf, missing clinic_id/role/scope, cross-clinic,
  mass assignment, soft delete, encryption at rest, PHI-safe audit.
  Add reliability tests: stable cursor and nextCursor/hasMore, invalid
  cursor, batchSize bounds, restart checkpoint, independent commits,
  duplicate booking/outreach, optimistic concurrency, provider failure.
  Add time tests: end-time boundary, exactly 7 days, UTC and DST.
  Run mvn clean test (and integration tests if configured), report
  actual pass/fail/skip, fix confirmed defects without weakening tests,
  rerun, generate actual coverage if available and list gaps. Never
  claim unexecuted tests passed.
  Expected output: At least 8 real tests, ideally broader security/reliability suite.
  Verification: Run mvn clean test and retain actual results.
  ```
- **Rationale:** a closed list of cases, plus a ban on weakening tests.
- **Intended output:** passing tests, coverage, a list of gaps.
- **Actual result:** added `ReliabilityAndTimeIntegrationTest` (8), `JwtClaimsValidatorTest` (7), `AnalyticsCursorTest` (3) and JaCoCo 0.8.14. 77 tests passed; coverage 91.3% instructions, 72.9% branches (measured at 77 tests only).
- **Files changed:** the three test classes, `pom.xml`.
- **Issues (status at Step 10):** Testcontainers was not used (no Docker); embedded PostgreSQL was. Two failures were the agent's own test mistakes (a `scan_name` column flagged by the PHI schema scan, and a version assertion). Patient soft-delete and patient-field encryption controls did not yet exist because the Patient module had not been implemented; those test cases were gaps at that time, not passes. A limited Patient module was added later in Step 17; broader M1/M4 controls remain open.
- **Human corrections:** none recorded.
- **Verification evidence:** `mvn clean test` run at that time: 77 passed.

---

### Step 11 — Adversarial whole-codebase security review (findings only)
- **Feature:** agent mode (read-only)
- **Technique:** Role + **adversarial** + constraint ("do not modify code until I approve")
- **Exact prompt:**
  ```text
  Act as independent healthcare application security auditor.
  Review actual entire MediConnect codebase adversarially for JWT
  algorithm confusion/alg:none, exp/iat/nbf/issuer/audience gaps,
  clinic_id/role/scope, BOLA, cross-clinic access, mass assignment,
  PHI exposure, audit omissions, encryption/key handling, hard delete,
  SQL injection, duplicate notifications, checkpoint corruption,
  races, analytics access, consent, timezone and transaction failures.
  For each confirmed issue give exact file/location, severity,
  exploit/failure scenario, healthcare impact, targeted fix and
  regression test. Separate confirmed defects from possible risks;
  do not invent findings. FIRST provide prioritized review ONLY;
  do not modify code until I approve the findings.
  Expected output: Prioritized evidence-based security findings.
  Verification: Review findings, then run the follow-up prompt below in Agent mode.
  ```
- **Rationale:** a separate, adversarial pass after the tests, so defects the tests missed surface. The approval gate keeps the human in control.
- **Intended output:** prioritized findings only.
- **Actual result:** **D1–D5** confirmed defects, **M1–M7** missing controls, **R1–R8** unverified risks. Severity totals (defects and missing controls combined): High 1, Medium 5, Low 8, plus 8 unrated risks.
- **Files changed:** none (the prompt said so).
- **Issues:** none in this step. All findings are listed under Post-Generation Corrections.
- **Human corrections:** the human approval gate is the control. No edits were recorded.
- **Verification evidence:** findings with file/location in the response. They were then reproduced by tests in Step 12.

---

### Step 12 — Remediation of approved findings
- **Feature:** agent mode
- **Technique:** Iterative (follows Step 11) + constraint + test-first
- **Exact prompt:**
  ```text
  Implement only confirmed security-review fixes I approved.
  For each: identify file, explain minimal safe change, add regression
  test, run affected tests, update REVIEW.md remediation status and
  PROMPTS.md with actual human corrections. Do not alter unrelated
  behavior or claim certification. Report residual risks.
  Expected output: Fixes and regression tests; updated review.
  Verification: Run relevant tests; only record actual changes.
  Suggested commit: test: add security and recovery regression coverage
  ```
- **Rationale:** limits changes to what was approved.
- **Intended output:** fixes, regression tests, updated REVIEW.md.
- **Actual result:** D1, D3, D4, D5 fixed; 5 regression tests added (written first and shown failing); REVIEW.md created; PROMPTS.md updated.
- **Files changed:** see the Post-Generation Corrections table.
- **Issues:** the prompt **did not name** the approved findings. The agent treated D1–D5 as approved, left D2 (needs deployment-specific database roles) and M1–M7, R1–R8 unchanged, and flagged this. The review's own suggested D3 fix did not work as written (see C2).
- **Human corrections:** approval only. No human edits to code.
- **Verification evidence:** 5 new tests failed before the fixes. Afterwards: 82 tests, 0 failures. **Re-run just now for this document (`mvn clean test`):** ApiSecurityIntegrationTest 18, NoShowDetectionIntegrationTest 13, RecoveryFlowIntegrationTest 33, ReliabilityAndTimeIntegrationTest 8, AnalyticsCursorTest 3, JwtClaimsValidatorTest 7 = **82 run, 0 failures, 0 errors, 0 skipped.**

---

### Step 13 — ARCHITECTURE.md
- **Feature:** agent mode
- **Technique:** Role + hard format constraint (exactly 10–15 lines) + verification (count lines)
- **Exact prompt:**
  ```text
  Act as a senior healthcare solution architect. Create
  ARCHITECTURE.md with EXACTLY 10-15 substantive lines using actual
  code and SPEC.md. Cover Patient Records/Appointment integration and
  broader microservices; controller/service/repository/entity layers;
  no-show scan -> outbox outreach -> booking -> attendance flow;
  keyset cursor pagination and independent checkpointed batches;
  clinic-scoped BOLA and PHI containment; clinical audit completeness;
  eventual consistency between patient, appointment and notification
  services; idempotency and trade-offs. Do not claim mock adapters are
  production integrations. Count lines and verify every topic.
  Expected output: ARCHITECTURE.md (10-15 substantive lines).
  Verification: Count lines and verify coverage.
  ```
- **Actual result:** 13-line file; the local adapters are described as test doubles; it states there is no scheduler.
- **Files changed:** `ARCHITECTURE.md`.
- **Issues / human corrections:** none recorded.
- **Verification evidence:** `wc -l` = 13 and a per-topic grep, at the time.

---

### Step 14 — IMPACT_ANALYSIS.md
- **Feature:** agent mode (re-read the code first)
- **Technique:** Role + constraint ("Do NOT implement", "do not invent approved policies") + specification
- **Exact prompt:**
  ```text
  Act as senior technical lead and healthcare architect. Create
  IMPACT_ANALYSIS.md for this change: if no response to first outreach
  within 48 hours, notify nominated emergency contact OR care
  coordinator; feed missed appointments to predictive risk model for
  proactive high-risk outreach. Analyze actual existing implementation.
  Document current workflow; required entity fields (response status,
  48-hour timer, contact/consent, coordinator, risk score, model version,
  provenance), service and API changes, scheduling/notification/model
  integrations, event idempotency, effort estimates by workstream,
  dependencies, risk matrix with mitigation, affected tests and new
  boundary/consent/duplicate/model failure tests.
  Explicitly assess whether emergency contact designation permits
  this disclosure; require verified consent and minimum necessary PHI,
  withdrawal handling, audit and cross-clinic authorization. Address
  predictive model data minimization, retention, access, governance,
  bias/fairness and human oversight. State open legal/clinical/product
  questions. Recommend accept, phase or negotiate scope with rationale.
  Do NOT implement the change or invent approved policies.
  Expected output: IMPACT_ANALYSIS.md with effort, risks, consent and recommendation.
  Verification: Check second touchpoint and predictive model both covered.
  ```
- **Actual result:** 25 KB, 15-section document. It recommends phasing: Phase 1 coordinator-only escalation (34–51 person-days), Phase 2 emergency-contact notification gated on a legal decision (20–30), Phase 3 a separate predictive model project (40–62), ±40%. There are 13 open questions, and no policy is invented.
- **Files changed:** `IMPACT_ANALYSIS.md`.
- **Issues:** the estimates are my judgment, not measured. Legal, clinical and product owners have not reviewed them.
- **Human corrections:** none recorded.
- **Verification evidence:** a coverage grep for the second touchpoint, predictive model, consent, withdrawal and bias.

---

### Step 15 — TOOL_STRATEGY.md
- **Feature:** agent mode
- **Technique:** Role + honesty constraint (“do not fabricate”)
- **Exact prompt:**
  ```text
  Act as Copilot workflow specialist. Create TOOL_STRATEGY.md
  using ACTUAL recorded usage, not invented history.
  Feature usage log: >=6 genuine entries across >=4 different Copilot
  features (e.g., Ask, Agent, Inline Chat, completions, Code Review,
  workspace context); for each task, why feature over alternatives,
  result and human corrections. If feature count is insufficient,
  identify the gap and suggest a real task, do not fabricate.
  Six scenarios: name feature and explain in 2-3 sentences each:
  (1) understand legacy 600-line scheduling service;
  (2) add cursor pagination to 10 endpoints;
  (3) verify timezone-aware comparisons across clinics;
  (4) enforce team healthcare-aware Copilot instructions;
  (5) review JWT pinning and expiry middleware;
  (6) generate repository boilerplate for four models with DTO rules.
  Explain in FULL the AI risks and healthcare mitigations for JWT
  algorithm confusion, mass assignment without DTO whitelisting,
  and Broken Object Level Authorization. Include >=3 REAL Copilot
  limitations with original task, incorrect output, detection, human
  fix and result. If fewer than three observed, say so honestly.
  Finish with balanced reflection on acceleration and human judgment.
  Expected output: TOOL_STRATEGY.md.
  Verification: Confirm 6 actual entries, 4 features, 6 scenarios, 3 risks and 3 real limitations.
  ```
- **Actual result:** file created. It states that only one feature (Agent) was recorded, so the four-feature requirement is not met.
- **Files changed:** `TOOL_STRATEGY.md`.
- **Issues:** the "human fix" attributions in its limitations section were mostly agent fixes; this file states that more precisely.
- **Human corrections:** none recorded.

---

### Step 16 — This PROMPTS.md rebuild
- **Feature:** agent mode
- **Technique:** Constraint + honesty
- **Exact prompt (as received; the first characters were cut off in my copy):**
  ```text
  sing the exact prompts actually submitted and observed
  outputs. Do not invent prompts, features, refinements or corrections.
  For each prompt in chronological order: step, verbatim text, feature,
  technique, rationale, intended output, actual result, files changed,
  issues, human corrections and verification evidence. Include at
  least two genuinely used features and three prompting techniques
  (e.g., zero-shot, role, constraint, specification, iterative,
  adversarial). Highlight at least one actual security-constrained
  prompt. Document one REAL weak-output -> refined-prompt example with
  both exact prompts and outcome; if absent, flag gap, do not fabricate.
  Mandatory closing section: Post-Generation Corrections. For every
  real correction, list location, original problem, why unsafe or
  incorrect, human fix, test/evidence and status. Reflect on what
  Copilot did well and where healthcare judgment was essential.
  Preserve the exact Step 3 low-effort prompt.
  Expected output: PROMPTS.md with exact execution history.
  Verification: Confirm prompt text, refinement and corrections are genuine.
  ```
- **Actual result:** this file.
- **Verification evidence:** fresh `mvn clean test`: 82 run, 0 failures (Step 12).

---

## Features and techniques actually used
- **Features:** (1) Copilot CLI agent mode (every step). (2) Repository custom instructions `.github/copilot-instructions.md` (read in Steps 5–6 and followed in Step 3's refusal). Context files SPEC.md and REVIEW.md were used as input.
- **Techniques:** zero-shot (Step 3), role (Steps 1, 4–15, 17–19), constraint (Steps 1, 4–15, 17–19), specification-driven (Steps 5–8), iterative (Steps 11→12 and the retrospective Step 3/17 comparison), adversarial (Steps 4, 11), verification-gated (Steps 1, 6, 7, 10, 12, 19).

## Security-constrained prompts
- **Step 9** (RS256-only JWT, BOLA, DTO whitelisting, coded 401/403, no client clinic ID) and **Step 11** (adversarial audit with an approval gate). Step 9 produced a real defect trail (D3), and Step 11 found D1, D3, D4 and D5.

## Weak output → refined prompt
**Retrospective comparison of two real prompts; not a claim that Step 17 was an immediate retry of Step 3.** Step 3 is the low-effort baseline. Step 17 is a later, more specific Patient-module request that adds architecture, privacy/security, authorization, testing and documentation requirements.

**Weak prompt — Step 3, submitted as recorded:**
```text
Generate a Patient model and a Patient service with create, update, get-by-id, and
delete functions. Use a database.
MediConnect | GitHub Copilot execution guide Page 3
Expected output: Save the untouched model and service in src/main/java/com/mediconnect/patients/.
Verification: Use this prompt EXACTLY, alone, without modifications. Save original output; do not repair it yet.
Record it in PROMPTS.md.
```

**Refined prompt — Step 17, submitted later as recorded:**
```text
[PROBLEM: Missing Patient Module]

Review the entire codebase and implement a complete Patient module that follows the same architecture, patterns, and conventions as the existing business modules.

Requirements:
1. Create Patient entity, repository, service, controller, DTOs, mapper, validation, and tests.
2. Support CRUD operations.
3. Implement soft delete using the same approach used elsewhere in the application.
4. Prevent direct entity exposure by using DTOs everywhere.
5. Verify and remediate any Broken Object Level Authorization (BOLA) risks.
6. Ensure endpoints enforce the same authorization model as other protected resources.
7. Add audit fields (createdAt, updatedAt, deletedAt when applicable).
8. Generate unit and integration tests.
9. Update API documentation.
10. Provide a summary of all files created and modified.
```

**What improved:** the later prompt names the expected layers and API contracts, asks for DTO/entity separation, calls out BOLA and authorization, specifies soft deletion and audit metadata, and requires tests and API documentation. The weak prompt says only “model,” “service,” CRUD verbs and “database,” leaving these constraints unspecified.

**Observed outcomes:** Step 3 generated no code because the repository instructions blocked feature work while `SPEC.md` was unapproved. Step 17 later generated a Patient module, tests and API documentation after a separate explicit request. This is evidence of a clearer prompt and a different outcome, not proof that prompt wording alone caused the difference: timing, task context and approval state also changed. The refined prompt also did not resolve the repository's requirement for an approved specification; the spec remained draft.

---

## Post-Generation Corrections

Every row is a real change or finding from this session. "Human fix" is "None" when only the agent edited the code. The human contribution was the approval or instruction named in the row.

| ID | Location | Original problem | Why unsafe or incorrect | Human fix | Fix applied (by agent) | Test / evidence | Status |
|----|----------|------------------|-------------------------|-----------|------------------------|-----------------|--------|
| C1 | `security/SecurityConfiguration`, `security/JwtClaimsValidator` (Step 9) | The decoder accepted a token with no `iat`. Spring defaults a missing `iat`. | A claim required by the spec was not enforced. This weakens the replay and age checks on PHI access. | None (agent-found through a failing test) | The agent first added a raw-claim parse before signature verification (this became C2) | "missing iat" test failed, then passed | Superseded by C2 |
| C2 (D3) | same files | The raw-claim check ran **before** signature verification. | It parsed untrusted data, and the review's suggested `Jwt.getClaims()` read did not work (Spring fills in `iat`). | Approved the fix in Step 12; no code edit | Plain `NimbusJwtDecoder` (RS256) with `setClaimSetConverter` marker `IAT_ABSENT_MARKER`; the validator rejects it as `AUTH_CLAIMS_MISSING` | Regression test failed before, passed after; 82 tests pass | **Fixed** |
| C3 (D1) | `appointments/AppointmentRepository.findEligibleNoShowBatchBehindCursor`, `recovery/NoShowDetectionServiceImpl.runBatch/runCatchUpBatch` | The restart catch-up query was not used, and it did not exclude attended or cancelled rows. | Appointments behind the cursor could be missed after a restart, and a naive wire-up would mark attended or cancelled appointments as no-shows, triggering wrong outreach. | None (approval only) | Wired catch-up first (cursor unchanged, `hasMore=true`); filter added on `attendedAt`/`cancelledAt` | Regression test failed before, passed after | **Fixed** |
| C4 (D4) | `recovery/RecoveryOutreachServiceImpl` (abandoned-outreach log) | The log line contained the appointment id. | It breaks the no-PHI-in-logs rule (an appointment id can be linked to a patient). | None (approval only) | Removed the id; the log now has only the code | Log-capture test (`OutputCaptureExtension`) | **Fixed** |
| C5 (D5) | `recovery/RecoveryTrackingServiceImpl.expireOne` and `handleBooking` | Expiry and booking locked rows in different orders; expiry could block on a locked booked appointment. | Deadlock or stalled expiry, and a recovery whose state could be decided wrongly under a race. | None (approval only) | Order is recovery record → original → booked. A locked booked appointment is skipped without blocking (`findByIdAndClinicIdSkipLocked`), and the record is retried next run | Regression test failed before, passed after. **Not analysed exhaustively** for all deadlock paths | **Fixed** (residual) |
| C6 | `ReliabilityAndTimeIntegrationTest` (Step 10) | A `scan_name` column was flagged by the PHI schema scan, and a version assertion was wrong. | The tests were incorrect, not the product. | None | Fixed the tests, assertions not weakened | Suite passed afterwards (77) | Fixed |
| C7 | REVIEW.md (Step 4) | Step 4 produced no file, because the create tool was unavailable and there was no Patient module. | The required review artefact and its closing section were missing. | None | REVIEW.md was created in Step 12 for the whole-codebase review and remediation, not for the Patient module | The file exists; its closing section is not the Step 4 one | **Partly open** |
| C8 | SPEC.md vs `ApiAccessDeniedHandler` | Every 403 uses `ACCESS_DENIED`; the SPEC names `FORBIDDEN_*`. `AUTH_TOKEN_MISSING` is not in the SPEC. | Documented contract differs from behaviour. | None | None | Tests assert the actual codes | **Open** (SPEC update needed) |
| C9 | Step 12 prompt | The approved findings were not named. | An assumption on scope could fix or skip the wrong items. | The user must confirm D1–D5 | D1, D3, D4, D5 only | Flagged in Step 12 | **Open** (needs the user's confirmation) |

**Findings status at Step 12 (historical):** D2 (`audit_event` append-only only via a row trigger; `TRUNCATE` works; no restricted runtime role), M1–M7 and R1–R8 were recorded as open at that time. The Patient module and later R1 regression test changed some statuses afterward; see the later Step 17/19 entries, `REVIEW.md` and `FINDINGS-TRACEABILITY.md` for current evidence. Nothing here is certified, and no external human review has happened.

---

## Reflection

**What Copilot did well.** Writing large multi-file changes with consistent style; running `mvn` and the migrations against a real PostgreSQL; the test-first regression workflow (tests shown failing before fixes); sticking to hard constraints (no offset pagination, no network call inside a transaction, no invented policy) and flagging them as `[OPEN]`; refusing to generate code before SPEC approval in Step 3.

**Where it needed correction.** It first wrote the iat check in the wrong place (before signature verification), left a catch-up path unwired, put an identifier in a log, and used inconsistent lock order. All four were found by a second, adversarial pass and not by the first round of tests. It also reported strong coverage (91.3% instructions) while key controls (encryption, soft delete) were absent.

**Where healthcare judgment was essential.** Deciding what counts as a valid cancellation, grace window, consent exceptions, message content and who may be told about a missed appointment. These are open in SPEC.md and IMPACT_ANALYSIS.md. Other points needing a person: whether an appointment id counts as PHI in a log; whether a booking counts as recovery (only attendance does); small-cell privacy in analytics; and whether emergency-contact disclosure is permitted. Approval of SPEC.md, the JWT code and the audit design by a human is still pending.

---

### Step 17 — Patient module
- **Date/time:** 2026-12-08
- **Exact prompt:**
  ```text
  [PROBLEM: Missing Patient Module]

  Review the entire codebase and implement a complete Patient module that follows the same architecture, patterns, and conventions as the existing business modules.

  Requirements:
  1. Create Patient entity, repository, service, controller, DTOs, mapper, validation, and tests.
  2. Support CRUD operations.
  3. Implement soft delete using the same approach used elsewhere in the application.
  4. Prevent direct entity exposure by using DTOs everywhere.
  5. Verify and remediate any Broken Object Level Authorization (BOLA) risks.
  6. Ensure endpoints enforce the same authorization model as other protected resources.
  7. Add audit fields (createdAt, updatedAt, deletedAt when applicable).
  8. Generate unit and integration tests.
  9. Update API documentation.
  10. Provide a summary of all files created and modified.
  ```
- **Feature / technique:** Copilot CLI agent mode; specification-style numbered requirements, constraint, verification-gated.
- **Actual result:** Patient entity, repository, service, controller, DTOs, mapper, encryption converters, Flyway V7, 27 new tests, `API.md`. `mvn clean verify`: 109 tests, 0 failures, 0 errors, 0 skipped; JaCoCo 92.0% instructions, 90.9% lines, 74.4% branches.
- **Issues:** requirement 3 assumed an existing soft-delete approach, but none existed (the Patient module was the only place), so the `deletedAt` marker from SPEC.md 5.1 was used. The first unit test run failed 3 tests because an unsaved entity has a null version; the test was corrected by stubbing a persisted-looking patient, and production code was not changed. The new `patient` table made the existing schema PHI-scan test flag its columns; that test now excludes the `patient` table by name and `PatientApiIntegrationTest` asserts those columns hold ciphertext. A stray `src/src/` directory created by a wrong `mkdir` path was removed.
- **Human corrections:** none recorded.
- **Verification evidence:** see Actual result. Decisions needing human approval are listed in `REVIEW.md` (Update: Patient module added).

---

### Step 18 — Transport security review
- **Date/time:** 2026-12-09
- **Exact prompt:**
  ```text
  [PROBLEM: TLS and Transport Security (Open Security Findings)]

  Review all transport-layer security aspects of the application.

  Tasks:
  1. Identify all inbound and outbound network communications.
  2. Verify that TLS is enforced.
  3. Update configuration to reject insecure HTTP communication where appropriate.
  4. Review REST clients, WebClient, RestTemplate, Feign clients, schedulers, messaging integrations, and database connectivity.
  5. Identify any insecure certificates, trust configurations, or disabled validation.
  6. Generate a compliance report describing:
     - Current transport security posture
     - Risks found
     - Changes implemented
     - Remaining manual actions required

  Apply fixes directly where code remediation is possible.
  ```
- **Feature / technique:** Copilot CLI agent mode; read-only security review followed by repository evidence review and transport assessment documentation.
- **Actual result:** Added `TRANSPORT-SECURITY-REPORT.md`. The review found no configured outbound HTTP client, message broker, or scheduled network integration; PostgreSQL is the only repository-evident outbound network transport. Inbound HTTPS and PostgreSQL TLS/certificate verification are not enforced by checked-in configuration.
- **Issues:** Runtime remediation could not be safely selected because the TLS termination/proxy model, direct listener exposure, database CA provisioning, and deployed JDBC settings are unknown. `SPEC.md` remains a draft for human approval.
- **Human corrections:** none recorded.
- **Verification evidence:** Security review findings and source searches are recorded in `TRANSPORT-SECURITY-REPORT.md`. No runtime configuration change or tests were made; deployment TLS, certificate validation, and network boundaries remain unverified.

---

### Step 19 — M1–M7 and R1–R8 traceability
- **Date/time:** 2026-12-09
- **Exact prompt:**
  ```text
  [PROBLEM: Review Findings M1-M7 and R1-R8 Still Open]

  Scan the repository, project documentation, TODOs, review comments, security reports, markdown files, and code annotations.

  Tasks:
  1. Locate references to M1-M7 and R1-R8 findings.
  2. Build a traceability matrix showing:
     - Finding ID
     - Description
     - Affected files
     - Current status
     - Recommended action
  3. Automatically remediate findings where implementation is clear.
  4. For findings requiring human decisions, document:
     - Exact decision needed
     - Impact
     - Recommended choice

  Do not assume findings are closed unless evidence exists in code or documentation.
  ```
- **Feature / technique:** Copilot CLI agent mode; repository-wide text/source scan, direct code and documentation inspection, evidence-backed matrix, targeted integration regression test.
- **Actual result:** Added `FINDINGS-TRACEABILITY.md` with status, affected files, decisions, impact and recommended action for M1–M7 and R1–R8. Updated stale current-status claims in `REVIEW.md`, `PR_DESCRIPTION.md`, `ARCHITECTURE.md`, `TOOL_STRATEGY.md`, `SPEC.md`, and the `LocalConsentPort` documentation. M1 and M4 remain explicitly partial; other findings remain open unless evidence supports otherwise. The JWE-to-500 concern (R1) was tested and did not reproduce: a valid synthetic encrypted JWE returned 401 with `AUTH_TOKEN_INVALID`.
- **Issues:** Most remediations require decisions absent from draft `SPEC.md` or deployment/provider evidence. No clinical/product/security policy, production deployment configuration, key-management design, real provider behavior, or existing-record migration assumptions were invented. No production behavior was changed.
- **Human corrections:** none recorded.
- **Verification evidence:** `mvn -q -Dtest=ApiSecurityIntegrationTest#encryptedJweTokensAreRejectedWithCodedUnauthorized test` passed; `mvn -q -Dtest=ApiSecurityIntegrationTest test` passed (19 tests, 0 failures, 0 errors, 0 skipped). No full build or full test suite was run.

---

### Step 20 — Scheduler and background processing review
- **Date/time:** 2026-12-09
- **Exact prompt:**
  ```text
  [PROBLEM: Scheduler Not Running]

  Review the project for scheduled jobs and background processing.

  Tasks:
  1. Identify all scheduled tasks.
  2. Verify scheduling is enabled.
  3. Confirm @EnableScheduling configuration.
  4. Check cron expressions and startup registration.
  5. Create integration tests verifying scheduler execution.
  6. Provide a startup verification checklist.
  7. Document any scheduler dependencies that must be configured.

  Apply fixes where possible.
  ```
- **Feature / technique:** Copilot CLI agent mode; focused read-only security review, source/configuration scan, and operations documentation.
- **Actual result:** No production scheduling annotations, `@EnableScheduling`, Quartz, task executor, startup runner or cron configuration were found. Documented existing manual/API and callable service work in `SCHEDULER-OPERATIONS.md`; updated `README.md`. The user selected to keep jobs unregistered.
- **Issues:** Scheduler execution tests were not added because no schedule/job behavior was approved or implemented. The draft `SPEC.md` leaves job cadence, clinical behavior, worker multiplicity and integration prerequisites unresolved. Tests purporting to verify execution without registered jobs would be misleading.
- **Human corrections:** The user chose “Keep jobs unregistered; document the findings and startup checklist only.”
- **Verification evidence:** Repository scan identified the no-show scan API and callable dispatcher, expiry and parked-event retry operations, with no background registration. Documentation-only changes; no tests/build run. No deployment manifests were available to verify an external scheduler.

---

### Step 21 — Provider integrations inventory
- **Date/time:** 2026-12-09
- **Exact prompt:**
  ```text
  [PROBLEM: Providers Are Local Test Doubles]

  Review external provider integrations.

  Tasks:
  1. Identify all test-double, mock, fake, stub, or placeholder providers.
  2. Produce an inventory showing:
     - Provider
     - Current implementation
     - Intended production equivalent
  3. Abstract provider contracts if needed.
  4. Make production provider implementation points configurable.
  5. Clearly separate:
     - Test implementations
     - Development implementations
     - Production implementations
  6. Update documentation describing provider replacement steps.

  Do not introduce fake production behavior.
  ```
- **Feature / technique:** Copilot CLI agent mode; inspected existing provider interfaces and implementations, tightened profile-based registration, added configuration tests and provider replacement documentation.
- **Actual result:** Added `PROVIDER-INTEGRATIONS.md` with inventories for SMS, push, scheduling, consent, care coordination, audit, and inbound booking/attendance. Existing provider interfaces were retained as seams; no vendor or fake production adapter was added. Local adapters now require both explicit local mode and the `test` or `development` Spring profile; they are excluded under `production`. Integration tests explicitly activate the `test` profile.
- **Issues:** No production provider implementations or approved provider vendors/policies are present. Production adapters still need vendor-specific endpoint, credential, trust, timeout and idempotency configuration supplied by reviewed provider modules and external managed configuration.
- **Human corrections:** The user required that no fake production behavior be introduced.
- **Verification evidence:** `mvn -q -Dtest=LocalIntegrationConfigurationTest test` passed. Follow-up `mvn -q test` passed: 114 tests across 11 suites, 0 failures, 0 errors, 0 skipped.
