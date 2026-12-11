# REVIEW.md — MediConnect security review and remediation status

Scope: the code under `src/main/java/com/mediconnect/**`, Flyway migrations, `application.properties` and the tests, as
of 2026-12-08. This is an engineering review by an AI assistant, not a certification (not HIPAA, SOC 2 or any other
attestation). A human security engineer has not yet reviewed it. An early Patient prompt and review attempt
(PROMPTS Steps 3–4) did not produce the Patient module or a saved review at that time; this file records the later
whole-codebase review and subsequent updates.

## Findings and remediation status

| ID | Severity | Type | Location | Status |
|---|---|---|---|---|
| D1 | Medium | Confirmed defect | `NoShowDetectionServiceImpl.runBatch`; `AppointmentRepository.findEligibleNoShowBatchBehindCursor` | **Fixed** 2026-12-08 |
| D2 | Medium | Confirmed defect | `V5__audit_event.sql`; single datasource role | **Open** (not approved or implemented) |
| D3 | Low | Confirmed defect | `SecurityConfiguration` (claim presence checked before signature) | **Fixed** 2026-12-08 |
| D4 | Low | Confirmed defect | `RecoveryOutreachServiceImpl.recordOutreachAbandoned` (appointment id in log) | **Fixed** 2026-12-08 |
| D5 | Low | Confirmed defect | `RecoveryTrackingServiceImpl` lock-order inversion | **Fixed** 2026-12-08 (see note) |
| M1 | High | Missing control | Encryption at rest, TLS to the database | **Partly addressed** (selected Patient fields encrypted; remaining field scope, KMS/rotation, database/backup encryption and verified TLS open) |
| M2 | Medium | Missing control | Maximum token lifetime, revocation | **Open** |
| M3 | Medium | Missing control | Real consent source; local-mode guard | **Open** (local adapters are explicit-only; no production consent integration or production-profile prohibition) |
| M4 | Medium | Missing control | Patient soft delete, exclusion from care workflows, retention | **Partly addressed** (Patient CRUD excludes deleted records; no-show/recovery do not check deletion; retention/purge open) |
| M5 | Low | Missing control | API rate limiting | **Open** |
| M6 | Low | Missing control | Key rotation | **Open** |
| M7 | Low | Missing control | Composite tenant foreign keys | **Open** |
| R1 | — | Unverified risk | Encrypted JWE may produce 500 rather than 401 | **Verified resolved for reported case** (synthetic JWE regression returns coded 401; see `FINDINGS-TRACEABILITY.md`) |
| R2–R8 | — | Unverified risks | Recovery-window anchor, provider idempotency, outbox lease/scheduling, unapproved outreach defaults, small-cell privacy, audit flooding, UTC analytics days | **Open; see `FINDINGS-TRACEABILITY.md`** |

D2 was listed as confirmed but was not part of this remediation round; it needs database roles and migration
changes that depend on the deployment environment.

## Remediation details

**D1: missed or late no-show detection.** The catch-up query existed but was never called. `runBatch` now calls it
first whenever the checkpoint holds a cursor. A catch-up batch marks the rows behind the cursor, renews the lease and
counters, and leaves the cursor unchanged. The query now excludes rows carrying `attended_at` or `cancelled_at`,
because the scan never marks them and they would otherwise be returned on every pass (an endless loop).
Test: `NoShowDetectionIntegrationTest.rowBehindTheCursorIsCaughtUpExactlyOnceAndContradictoryRowsDoNotLoopForever`.

**D3: pre-signature claim parsing.** The raw `JWTParser` check ran before signature verification, so an
unauthenticated caller could tell a missing claim from a bad signature. It is removed. A claim-set converter (which
runs only after the signature has verified) flags an absent `iat` that Spring would otherwise default; the validator
rejects the flag with `AUTH_CLAIMS_MISSING`. Forged tokens now always get `AUTH_TOKEN_INVALID`.
Test: `ApiSecurityIntegrationTest.unauthenticatedCallersCannotProbeClaimsBeforeTheSignatureIsVerified`.

**D4: identifier in logs.** The warning now logs the failure code only.
Test: `RecoveryFlowIntegrationTest.abandonedOutreachLogDoesNotContainTheAppointmentId`.

**D5: lock-order inversion.**
- Expiry takes the booked appointment with a non-blocking lock (`findByIdAndClinicIdSkipLocked`). If another
  transaction holds it, that recovery is deferred to the next expiry run instead of waiting.
- The hinted booking path now locks the recovery record before the original appointment, matching expiry.
- Tests: `expiryDefersARebookedRecoveryWhoseBookedAppointmentIsLockedByAnotherTransaction` and
  `hintedBookingLocksTheRecoveryRecordBeforeTheOriginalAppointment`, both in `RecoveryFlowIntegrationTest`.
- Note: a residual deadlock between paths not covered above (for example attendance on an appointment that is itself
  an original) was not analysed exhaustively. The database aborts one transaction in that case.

## Verification (actual)

`mvn clean test` after the changes: 82 tests, 0 failures, 0 errors, 0 skipped. Before the fixes, the 5 new
regression tests that cover D1, D3, D4 and D5 failed (3 in `RecoveryFlowIntegrationTest`, 1 each in
`NoShowDetectionIntegrationTest` and `ApiSecurityIntegrationTest`); each now passes. Embedded PostgreSQL (zonky) was
used; Docker and Testcontainers are not available on this machine.

## Residual risks

- D2 (audit integrity) remains open. M1–M7 are open or partly addressed as indicated in the findings table.
- R1 was exercised with a synthetic encrypted JWE and returned HTTP 401 with `AUTH_TOKEN_INVALID`; the suspected 500 was not reproduced. The regression test is in `ApiSecurityIntegrationTest`.
- R2: `noShowTimestamp` is the scan time, so late scans shift the recovery window; policy decision needed.
- R3: duplicate SMS after a timeout plus a channel change; depends on the real provider's idempotency.
- R4: claim timeout is configurable (`PT5M` default), but no scheduler invokes dispatcher/expiry/parked retry. R5: unapproved template and policy defaults. R6: small-count re-identification with `minCellSize=0`. R7: audit flooding by a valid low-privilege caller. R8: UTC, not clinic-local, analytics days.
- No production Patient, consent, SMS, push, scheduling or coordinator integration has been tested.
- SPEC.md has not been approved by a human, and the clinical rules in it are proposals. See `FINDINGS-TRACEABILITY.md` for affected files, exact decisions, impacts and recommended actions for each M/R finding.

## Issues Copilot Introduced That Required Human Judgment

Each item below is an actual mistake or gap in AI-generated output in this repository (evidence: failing tests, the
adversarial review and `PROMPTS.md` "Post-Generation Corrections"). The fixes were made by the AI assistant after the
user approved the findings; no human code edits are recorded, and a human security engineer has not yet reviewed them.

| Issue | What the AI got wrong | Why healthcare/security judgment was needed |
|---|---|---|
| D1 | The restart catch-up query was not wired in, and it did not exclude attended or cancelled rows. | Wiring it in naively would have marked attended or cancelled patients as no-shows and triggered wrong outreach. Deciding what "valid cancellation" means is a clinical policy question that is still open. |
| D3 | The first `iat` fix parsed untrusted claims before signature verification; the review's own suggested fix did not work because Spring defaults a missing `iat`. | Token validation order is a security decision, and the library default had to be recognised as unsafe. |
| D4 | A log line contained an appointment id. | Whether an appointment id counts as PHI in operational logs is a privacy judgment. |
| D5 | Expiry and booking locked rows in different orders. | Choosing a lock order and deferring a locked record, instead of blocking, affects whether a patient's recovery state is decided correctly under a race. |
| Scope | "Fix approved findings" was applied to D1–D5 by assumption. | A person must confirm which findings are approved; D2 and M1–M7 were left open. |
| Patient module | The original low-effort Patient prompt produced no code, so soft delete, retention and Patient-level encryption/BOLA were absent at that point. | The refusal was correct while SPEC.md was unapproved. A Patient module was later added on request; remaining gaps are listed in the update below and `FINDINGS-TRACEABILITY.md`. |

Severity totals, counted from the findings table above: High 1 (M1), Medium 5 (D1, D2, M2, M3, M4), Low 6
(D3, D4, D5, M5, M6, M7), plus 8 unrated risks (R1–R8). An earlier chat summary said "Low 8"; the table count of 6 is
correct. Of the five confirmed defects, four are fixed and one (D2) is open.

## Update: Patient module added (not part of the original review)

Added `patients/` and `api/Patient*` on request. Reviewed by the AI assistant only; a human security review is pending.
- **BOLA:** repository has no unscoped `findById`; every lookup uses `(id, clinic_id, deleted_at IS NULL)`; PATIENT reads
  only their own id, CLINICIAN only with an existing appointment as provider, writes are ADMIN only; the service checks
  again after the route rule. Cross-clinic, non-owner, deleted and unknown ids give an identical 403 to non-admins and 404
  to admins of the same clinic. Covered by `PatientApiIntegrationTest` and `PatientServiceImplTest`.
- **Open or new gaps:** no foreign key from `appointment.patient_id` to `patient`; the no-show scan and recovery do not
  check whether a patient is soft-deleted (SPEC section 9 says deleted patients should be skipped); a stale write is
  rolled back without an audit row (`STALE_STATE`), and no multi-thread race test exists; clinician and patient reads
  return the full demographic set (minimum-necessary policy not decided); the clinician relationship rule and
  `sub == patient id` are assumptions (SPEC Q9); the AES key comes from one env var with no rotation (SPEC Q10); there is
  no list endpoint.
