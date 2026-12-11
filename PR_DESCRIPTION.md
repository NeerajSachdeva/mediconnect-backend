# PR: feat: implement missed appointment recovery with RS256-secured APIs, outbox outreach and regression coverage

> **Status:** draft for review. Not deployed. Not certified or assessed as compliant with HIPAA or any other regime. Commits are local only on branch `main`; nothing has been pushed. All figures below were measured in this workspace on 2026-12-08.

## 1. Business motivation
Missed appointments delay care. This change detects no-shows, contacts the patient (only with consent), helps them rebook, and counts a recovery **only if the patient attends within 7 days**. Patients with 3 or more no-shows in 90 days raise a care-gap alert to a care coordinator. Clinical rules come from `SPEC.md`, which is **not human-approved**; unresolved policy is listed in section 9.

## 2. Summary of changes
| Area | What the code does | Main locations |
|---|---|---|
| Patient Records | CRUD for `Patient` (`POST/GET/PUT/DELETE /patients`): DTOs and mapper, AES-256-GCM field encryption, soft delete via `deletedAt`, optimistic locking, clinic-scoped BOLA checks in the service, audit of every action, Flyway V7. No list endpoint. See `API.md`. | `patients/`, `api/Patient*`, `V7__patient.sql` |
| Persistence and migrations | Entities `Appointment`, `RecoveryRecord`, `RecoveryOutreach`, `CareGapAlert`, `ScanCheckpoint`, `OutboxEvent`, `InboundEvent`, `AuditEvent`; `@Version` locking; Flyway V1–V6 (V4 holds the two SPEC composite indexes). | `appointments/`, `recovery/`, `audit/`, `db/migration/` |
| No-show scan | Keyset batches over the clinic/status/endTime/id index; each batch commits in its own `REQUIRES_NEW` transaction together with the checkpoint; per-clinic lease; `FOR UPDATE SKIP LOCKED`; restart from the stored cursor; injected `Clock`. | `recovery/NoShowDetectionServiceImpl` |
| Recovery | State machine PENDING → OUTREACHED → REBOOKED → ATTENDED; booking alone is not success; same-patient and clinic checks; 7-day expiry; inbound-event ledger for duplicates and out-of-order events. | `recovery/RecoveryTrackingServiceImpl` |
| Outreach | Consent check, priority-slot request, minimal-PHI message, written to a transactional outbox; a dispatcher with backoff and bounded retries makes the calls outside any transaction. | `recovery/RecoveryOutreachServiceImpl`, `OutboxDispatcher` |
| Care gap | A deduplicated alert for 3 or more no-shows in 90 days (current included). | `recovery/CareGapEscalationServiceImpl` |
| APIs | `POST /scan/no-shows`, `GET /appointments/{id}/recovery`, `GET /analytics/no-shows` (HMAC keyset cursor, `nextCursor`/`hasMore`, daily aggregates). Whitelisted DTOs, central safe errors. | `api/*`, `analytics/*` |
| Audit | Append-only `audit_event` (row trigger); `JpaAuditSink` uses MANDATORY propagation, so an audit failure rolls back the action (fail closed). | `audit/JpaAuditSink`, `V5__audit_event.sql` |

## 3. AI disclosure
**Features genuinely used:** Copilot CLI agent mode (every task) and the repository custom instructions `.github/copilot-instructions.md`. SPEC.md and REVIEW.md served as context files. Ask, Inline Chat, completions and Code Review were **not** used (see `TOOL_STRATEGY.md`).

**Accepted vs overridden:**
- *Accepted as generated:* the entities, migrations, services, controllers and tests, after the agent's own compile and test runs.
- *Changed after review (by the agent, on your approval):* D1 (catch-up query), D3 (`iat` check), D4 (appointment id in a log line), D5 (lock order). See `REVIEW.md`.
- *Declined by the agent:* the Patient module in the original Step 3 prompt; it was implemented later at your explicit request.
- *Not overridden by a human in code:* `PROMPTS.md` records **no human code edits**. The human input was prompts, approvals and the decision to review adversarially.

**Estimated AI-generated vs hand-written:**
- *Method:* count lines in the delivered tree and subtract the lines a person wrote. Measured: **5,234** lines of main Java and **2,305** lines of test Java (`cat | wc -l`, comments and blanks included). Hand-written lines recorded: **none**, because no human edits are logged and git history was created only at submission (it cannot attribute lines).
- *Estimate:* **about 100% AI-generated, about 0% hand-written** by the recorded evidence. About 1 to 3% of the code was revised after review (D1, D3, D4, D5); that range is my estimate, not a measurement. Human contribution is in the prompts, approvals and specification decisions, and that is not counted as code. If someone edited files outside this session, this is wrong; please correct it.

## 4. Security note
**Implemented and covered by tests (executed):**
- **RS256 only:** one trusted public key (2048 bits or more); `alg:none` and other algorithms rejected (`SecurityConfiguration`, `JwtClaimsValidator`).
- **Claims:** `exp`, `iat`, `nbf`, `iss`, `aud`, `sub`, `clinic_id`, `role` and `scope` are required; a missing `iat` is rejected (`JwtClaimsValidator.java:37`); clock skew defaults to 60 s, capped at 5 minutes. Invalid auth returns a coded 401.
- **Authorization:** role and scope on each route (`SecurityConfiguration.java:67-71`); the clinic comes only from the token; coded 403 `ACCESS_DENIED`.
- **BOLA / clinic isolation:** appointment repositories extend `Repository` (no unscoped `findById`); lookups are by id and clinic, plus patient or provider. Cross-clinic, non-owner and nonexistent ids return the same 403.
- **DTO whitelist:** `ScanRequest` accepts only `batchSize` and `maxBatches`; unknown properties are rejected (`spring.jackson.deserialization.fail-on-unknown-properties=true`). No entity is bound from JSON.
- **PHI-safe logs:** a log-capture test checks the abandoned-outreach line; messages hold minimal data.
- **Audit:** state changes, denials and reads write audit events.

**Not implemented or not verified (do not treat as controls):**
- **Encryption at rest and TLS:** partly addressed (M1, High). Patient name, date-of-birth and phone fields are encrypted, but the complete PHI scope, managed key lifecycle, other linked tables, database/backup encryption and verified database TLS are not established.
- **Retention and purge:** soft delete exists for patients, but no retention or purge process (M4, SPEC Q4b).
- **Audit immutability:** the row trigger blocks UPDATE/DELETE, but `TRUNCATE` works and the app role owns the table (D2, open).
- **Token lifetime cap, revocation, rate limiting and key rotation** (M2, M5, M6): open.
- **Consent source:** only a local test double exists; there is no real consent system (M3).
- **Provider idempotency:** the outbox sends an idempotency key, but whether a real provider honours it is unverified.
- Resistance to deadlocks is tested for the known paths only, not exhaustively.
- **Finding status detail:** see [`FINDINGS-TRACEABILITY.md`](FINDINGS-TRACEABILITY.md) for M1–M7 and R1–R8, evidence, status and required decisions.

## 5. Tests executed
`mvn clean test` re-run on 2026-12-08: **109 run, 0 failures, 0 errors, 0 skipped** (82 before the Patient module, 27 added).

| Class | Tests | Type |
|---|---|---|
| `PatientApiIntegrationTest` | 12 | MockMvc + embedded PostgreSQL: Patient CRUD, DTO whitelist, encryption at rest, soft delete, BOLA, roles, 401 |
| `PatientServiceImplTest` | 6 | unit (Mockito): authorization matrix and audit |
| `PhiCipherTest` | 5 | unit: encryption |
| `PatientRequestValidationTest` | 4 | unit: validation and mapper |
| `ApiSecurityIntegrationTest` | 18 | MockMvc + embedded PostgreSQL: 401/403, JWT, BOLA, clinic isolation, mass assignment |
| `NoShowDetectionIntegrationTest` | 13 | integration: no-show, cancellation exclusion, chronic threshold, restart, independent commits |
| `RecoveryFlowIntegrationTest` | 33 | integration: consent, outbox, booking/attendance, expiry, duplicates, provider failure, log PHI |
| `ReliabilityAndTimeIntegrationTest` | 8 | integration: cursors, batch bounds, 7-day boundary, UTC/DST |
| `JwtClaimsValidatorTest` | 7 | unit |
| `AnalyticsCursorTest` | 3 | unit |

- **Database:** the tests use embedded PostgreSQL (zonky), which is real PostgreSQL. **Testcontainers was not used** because Docker is unavailable, so a Testcontainers run is unexecuted.
- **Coverage (JaCoCo, from the same run):** instructions 91.3% (7,572 of 8,297), lines 90.0% (1,526 of 1,696), branches 73.3% (412 of 562). Patient-field encryption and soft deletion are tested; remaining table, deployment encryption and retention controls are not established.
- **Later focused verification (2026-12-09):** after adding the encrypted-JWE rejection regression test, `mvn -q -Dtest=ApiSecurityIntegrationTest test` passed 19 tests. The 109-test full-suite result above predates that addition; the full suite was not rerun.
- **Not run:** load tests, penetration tests, a real SMS/push/scheduling provider, a real consent system.

## 6. Trade-offs
1. **Outbox eventual consistency.** A no-show is committed before the SMS or push is sent, so a patient may be contacted late or after they have already rebooked. *Mitigation:* the dispatcher retries with backoff and bounded attempts; booking and attendance are handled idempotently through the inbound ledger. *Residual risk:* **nothing schedules the dispatcher, expiry or parked-event retry** (only tests call them), and the configurable outbox claim timeout defaults to five minutes (R4). A duplicate send is possible across channels (R3).
2. **Mock providers.** `Local*` adapters let the flow run without credentials. They are test doubles active only with `mediconnect.integrations.mode=local`. *Residual risk:* no real integration was exercised, and there is no startup guard against local mode being enabled in production (M3).
3. **Checkpoint complexity.** Each batch commits with its cursor, under a lease and `SKIP LOCKED`, which makes restarts safe but adds lock-order risk. *Mitigation:* a fixed lock order (recovery record, original, booked) and a non-blocking lock in expiry. *Residual risk:* the lock order was not proven for every path.

## 7. Simulated peer review comments
*These three comments are **simulated**, written by me to illustrate review. No teammate wrote them. Locations were checked in the files.*

**Simulated peer review comment 1 (security: JWT).** `src/main/java/com/mediconnect/security/JwtClaimsValidator.java:37-46`. The validator requires `exp`, `iat` and `nbf` but does not cap `exp - iat`, so a token minted with a very long lifetime is accepted (M2). *Fix:* add a configured `maxTokenLifetime` to `JwtProperties` and reject tokens above it with `AUTH_TOKEN_INVALID`; add a regression test with a long-lived token. *Healthcare reason:* a stolen long-lived token gives sustained access to PHI, and there is no revocation list.

**Simulated peer review comment 2 (compliance: audit).** `src/main/resources/db/migration/V5__audit_event.sql:20-26`. The trigger `trg_audit_event_immutable` rejects row UPDATE and DELETE only. `TRUNCATE` is not blocked, and the application role owns the table (D2). *Fix:* a new migration that adds a statement-level `BEFORE TRUNCATE` trigger and a runtime role holding only INSERT and SELECT on `audit_event`; add a test that `TRUNCATE` and `DELETE` fail as that role. The existing tests that rely on `TRUNCATE` must then use the owner role. *Healthcare reason:* clinical audit records must be tamper-evident for access investigations.

**Simulated peer review comment 3 (privacy: analytics).** `src/main/java/com/mediconnect/analytics/AnalyticsProperties.java:19` and `NoShowAnalyticsServiceImpl.java:90`. `minCellSize` defaults to 0, so a day with a single no-show returns a breakdown that can identify a patient in a small clinic (R6). *Fix:* ask the privacy owner for a value (SPEC Q14 is open), then make the property required with no default and add a test that suppresses cells below it. *Healthcare reason:* small counts can re-identify patients.

## 8. Self-review checklist (evidence-based)
| Item | Result | Evidence |
|---|---|---|
| Build | Pass | `mvn clean test` compiled and ran 109 tests |
| Tests | Pass | 109 run, 0 failures, 0 skipped; Testcontainers not run |
| JWT | Pass, with gaps | RS256-only, claims required; no lifetime cap or revocation (M2, M6) |
| Authorization | Pass | BOLA and clinic tests in `ApiSecurityIntegrationTest`; unscoped `findById` absent |
| PHI | Partly | Log-capture and patient-field encryption tests pass; broader encryption and TLS remain open (M1) |
| Audit | Partly | Fail-closed writes; `TRUNCATE` not blocked (D2) |
| Migrations | Pass | V1–V6 applied; Hibernate validate passes on the embedded database |
| Indexes | Pass | Both SPEC composite indexes in V4 and in entity metadata |
| Pagination | Pass | Keyset only, no offset; HMAC cursor tested |
| Restart | Pass | Checkpoint restart and independent-commit tests |
| Secrets | Pass, not independently scanned | The required settings have no defaults and fail closed; the tests use generated keys. I did not run a secret scanner |
| Docs | Partly | SPEC.md differs from behaviour on 403 codes (`ACCESS_DENIED` vs `FORBIDDEN_*`); `PROMPTS.md` has gaps noted in it |

## 9. Known gaps and open clinical and product policy
- **Open policy (SPEC.md):** valid-cancellation window and grace period, outreach content (Q4), who is the identity link (Q9), small-cell privacy (Q14), consent exceptions and revocation (Q16), retention, priority-slot policy. Defaults in code are unapproved placeholders: `UNAPPROVED_SMS_TEMPLATE`, `UNAPPROVED_PUSH_TEMPLATE`, `sendWithoutPrioritySlot=true` (`RecoveryProperties.java:33-35`), `countRecoveredAsNoShow=true`.
- **Missing:** retention, scheduler, real adapters, key management and rotation (patient fields use an interim env-var key), database/TLS encryption, token revocation, patient list endpoint, a foreign key from `appointment.patient_id` to `patient`.
- **Review status:** D1, D3, D4, D5 fixed. D2, M1–M7, R1–R8 open (see `REVIEW.md`).
- **Approval:** SPEC.md and the security-critical code have had no human review.
- Out of scope: the 48-hour second touchpoint and the predictive model (see `IMPACT_ANALYSIS.md`).
- **Suggested commits:** `feat: implement missed appointment recovery system`, then `test: add security and recovery regression coverage`.
