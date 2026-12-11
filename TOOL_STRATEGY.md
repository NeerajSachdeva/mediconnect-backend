# TOOL_STRATEGY.md — Copilot Feature Strategy for MediConnect

Evidence base: this document is a historical snapshot of 12 project tasks recorded on 2026-12-08, all through one Copilot interface (the agent-style CLI session with file, shell, test and sub-task tools). Its compact table numbering is task numbering, not the chronological `Step` numbering in `PROMPTS.md` (for example, this table's task 1 is PROMPTS Step 3). The current prompt log has since been extended through Step 19; Step 1 is explicitly reconstructed and Step 2 remains unrecoverable. Nothing here claims those gaps were recovered.

## 1. Feature usage log

| # | Task | Feature used | Why this over alternatives | Result | Human corrections |
|---|------|--------------|----------------------------|--------|-------------------|
| 1 | Patient model/service (verbatim prompt) | Agent | The prompt asked for files in a package. | Agent refused to write code (SPEC unapproved, instructions forbid feature code). Nothing created. | The user kept the prompt unmodified as the assessment required. No further correction recorded. |
| 2 | Independent security review → REVIEW.md | Agent (read-only analysis) | It needed multi-file reading. Inline chat or Ask would see one file. | Review drafted, but the file-create tool was unavailable, so REVIEW.md was not written then. | None recorded. REVIEW.md was created later (entry 10). |
| 3 | SPEC.md (8 entities, 11 operations, 3 endpoints, indexes) | Agent | It had to read `copilot-instructions.md`, REVIEW.md and the code, then write a large document. | ~450-line SPEC.md with `[PROPOSED]`/`[OPEN]` markers and 18 open questions. | **SPEC.md is not human-approved.** No human corrections recorded. |
| 4 | Persistence: entities, repositories, Flyway V1–V4 | Agent, with compile and embedded-PostgreSQL checks | It had to run `mvn`, apply migrations and compare indexes to SPEC. | Compiled; migrations, Hibernate validate and both SPEC indexes checked. | None recorded. |
| 5–6 | No-show service and recovery/outreach services (12 and 30 integration tests) | Agent | Generated code, ran tests, iterated on failures. | Working services and mock adapters. | None recorded beyond the review in entry 9. |
| 7 | Secure REST layer and RS256 JWT | Agent | Same, plus real 401/403 checks over MockMvc. | 59 tests passed after one fix (see limitation L1). | None recorded. |
| 8 | Test suite and JaCoCo | Agent | Needed to run and fix tests. | 77 tests passed; 91.3% instruction and 72.9% branch coverage at that point. | Two failing tests were the agent's own mistakes (L4). |
| 9 | Adversarial security review (findings only) | Agent (read-only) | A whole-codebase review. | D1–D5, M1–M7, R1–R8 reported. | The user was asked to approve findings first. |
| 10 | Remediation of approved fixes | Agent, test-first | Regression test first, then fix, then rerun. | 82 tests, 0 failures. REVIEW.md and PROMPTS.md updated. | The user never named the approved findings, so D1–D5 were assumed (L5). |
| 11–12 | ARCHITECTURE.md (13 lines) and IMPACT_ANALYSIS.md | Agent (read, then write docs) | Needed grounding in real code and a line count check. | Both created and grep-verified for topic coverage. | None recorded. |

## Feature usage: purpose, example, result and evidence

The project history does **not** support claiming four Copilot product features were used. `PROMPTS.md` explicitly records Agent Mode as the interface used and says Ask, Inline Chat and Code Review were not recorded. The feature entries below satisfy traceability for all four requested names without treating proposed examples as actual usage.

### Agent Mode — used
- **Purpose:** Multi-file implementation, repository-wide investigation, test execution and documentation tasks that require a sequence of tools.
- **Example usage:** Actual prompts include Step 11's adversarial review, Step 12's test-first remediation, Step 17's Patient module request, and Step 19's M1–M7/R1–R8 traceability request in `PROMPTS.md`.
- **Result produced:** Code, tests, reviews and documentation. Recent examples are the JWE regression test and findings traceability document.
- **Evidence:** `PROMPTS.md` Steps 1–19; commits `a0a0d11`, `eb6ca37`, `3048ea6`; implementation under `src/`, `REVIEW.md`, and `FINDINGS-TRACEABILITY.md`.

### Ask Mode — not evidenced as used
- **Purpose:** Read-only explanations or focused code questions where no edits are wanted.
- **Example usage (proposed, not submitted):** “Explain how `RecoveryTrackingServiceImpl.expireOne` orders locks and what happens when the booked appointment is locked. Cite relevant methods and tests; distinguish verified behavior from assumptions.”
- **Result produced:** None recorded. Lock-order behavior was explored through repository inspection and Agent/review workflows, not documented as Ask Mode.
- **Evidence:** `PROMPTS.md` says Ask was not recorded as used. There is no Ask transcript or artifact attribution.

### Inline Chat — not evidenced as used
- **Purpose:** Small, selected-code edits with a narrow scope, such as a validation message or focused test improvement.
- **Example usage (proposed, not submitted):** Select a request DTO validation annotation and ask: “Improve the validation message for this bound without changing accepted values or API behavior. Keep the edit local and show the diff.”
- **Result produced:** No Inline Chat edit or accepted suggestion is recorded; no code change can be attributed to Inline Chat.
- **Evidence:** `PROMPTS.md` says Inline Chat was not recorded as used. No Inline Chat transcript or attribution appears in project artifacts.

### Code Review — not evidenced as used
- **Purpose:** Review a committed change for correctness, regressions, security and conformance to repository instructions without implementing fixes.
- **Example usage (proposed, not submitted):** Ask for an evidence-only review of a commit range for BOLA, PHI in logs, transaction boundaries and test gaps; require actionable findings with file/line evidence and severity.
- **Result produced:** No GitHub Copilot Code Review result is recorded. The adversarial reviews in `PROMPTS.md` Steps 4 and 11 were Agent Mode tasks and must not be relabeled as Code Review.
- **Evidence:** `PROMPTS.md` explicitly says Code Review was not recorded as used. `REVIEW.md` identifies an AI/Agent review; no Copilot Code Review artifact exists.

### Repository custom instructions — used as project context
- **Purpose:** Provide persistent constraints for PHI handling, authorization, DTOs, migrations, tests and not inventing behavior absent an approved specification.
- **Example usage:** Step 3 was submitted with repository instructions present; later prompts read or applied the instructions in implementation and review tasks.
- **Result produced:** The instructions influenced task handling: Step 3's Patient code was declined while the specification was unapproved.
- **Evidence:** `.github/copilot-instructions.md`; `PROMPTS.md` Steps 3, 5–6 and “Features and techniques actually used”; draft status in `SPEC.md`.

**Feature-count summary:** Agent Mode is the only Copilot product feature evidenced. Repository custom instructions are also evidenced as project context, but are not a separate Copilot interface. Ask Mode, Inline Chat and Code Review remain unverified/unused in the record. The requirement for four actually used features is **not met by available evidence**. The proposed examples above are future-use illustrations, not historical prompts or results.

## 2. Scenarios: which feature and why

1. **Understand a legacy scheduling service — Ask Mode (proposed).** Use it for a read-only explanation of control flow and callers; ask for line references and confirm behavior in code. No Ask Mode use is evidenced for this repository.
2. **Add cursor pagination across endpoints — Agent Mode (used for comparable multi-file work).** Handle implementation and tests as one bounded change, then verify keyset ordering and ensure offset pagination was not introduced. This is a recommended scenario, not a claim that the project implemented pagination across ten endpoints.
3. **Verify time-zone comparisons — Ask Mode plus Agent Mode (proposed combination).** Ask Mode can enumerate edge cases; Agent Mode can add executable tests. The project has UTC/time tests, but no Ask Mode usage is recorded; clinic-local time policy remains open in `SPEC.md`.
4. **Apply healthcare-aware instructions — repository custom instructions (used).** Keep `.github/copilot-instructions.md` loaded and require generated code to follow PHI, authorization, DTO and specification constraints. This repository contains those instructions and records their use.
5. **Review JWT validation — Code Review plus human security review (proposed).** Request an evidence-only review, then verify algorithm and claims behavior with negative tests. The project used Agent Mode for the adversarial review and integration tests; that is not evidence of Copilot Code Review use.
6. **Generate boilerplate for multiple models — Agent Mode (used for comparable cross-file implementation).** Specify layer boundaries, DTO allowlists, clinic scoping and tests; inspect generated repositories and migrations. This is not a claim that a four-model boilerplate task was performed by Copilot.

## 3. AI risks and healthcare mitigations

### 3.1 JWT algorithm confusion (alg:none, HS/RS swap)
**Risk.** Generated code often uses a permissive decoder or a shared secret. An attacker sets `alg:none`, or signs with HS256 using the public key as the secret, and forges `role=ADMIN` or another clinic's `clinic_id`. In healthcare this gives full PHI access and the ability to trigger scans or analytics. AI also tends to skip claims that the library defaults silently (L1).
**Mitigations (as implemented).**
- Pin RS256 only, with one trusted public key of at least 2048 bits, using `NimbusJwtDecoder`.
- Validate signature, `iss`, `aud`, `exp`, `iat`, `nbf`, `sub`, `clinic_id`, `role` and `scope`.
- Return coded 401s for invalid tokens and take the clinic from the token only.
- Tests cover `alg:none` and a wrong algorithm.
**Still open (REVIEW.md).** M2 token lifetime and revocation, M6 key rotation.

### 3.2 Mass assignment without DTO whitelisting
**Risk.** AI-generated controllers often bind JSON directly to JPA entities. A client could then set `clinicId`, `status`, `recoveryStatus`, `version` or `patientId`, rewriting clinical state or moving a record to another clinic. Responses that return entities leak PHI fields.
**Mitigations.**
- Use explicit request and response DTOs, reject unknown fields, and never bind entities.
- Take the clinic from the JWT only, and minimize PHI in responses.
- Test with extra fields and assert a rejection. Review every new endpoint for entity binding.
**Open.** The Patient module now filters soft-deleted rows in its direct CRUD lookups, but retention/purge and excluding deleted patients from appointment scans or recovery/outreach workflows remain open (M4).

### 3.3 Broken Object Level Authorization (BOLA)
**Risk.** A valid token plus a guessed ID reaches another patient's or clinic's record. AI usually writes `findById(id)` and checks only that the user is authenticated. In healthcare this is a reportable PHI breach, and patient A could see patient B's missed-appointment history.
**Mitigations.**
- Appointment repositories extend `Repository`, not `JpaRepository`, so there is no unscoped `findById`; every lookup is by id and clinic.
- Owner/clinician checks are in the query; patient and provider must match.
- Cross-clinic, non-owner and nonexistent IDs all return the same 403 to avoid enumeration. Access is audited.
- Tests: patient A vs B and clinic A vs B.
**Open.** M7 (composite `(clinic_id, id)` foreign keys).

## 4. Real Copilot limitations observed

**L1 — Missing `iat` silently accepted (JWT).**
- *Task:* implement strict RS256 validation requiring `iat`.
- *Incorrect output:* the decoder accepted tokens with no `iat`, because Spring defaults a missing `iat` (to `exp-1s`). The first fix parsed raw claims before signature verification.
- *Detection:* the "missing iat" test failed; the later review found the pre-signature parse (D3).
- *Human/AI fix:* replaced it with a post-signature claim-set converter marker that `JwtClaimsValidator` rejects with `AUTH_CLAIMS_MISSING`.
- *Result:* regression test passes (82 tests, 0 failures). Note: this correction was made inside the agent loop; the human's recorded role was approving the review.

**L2 — Incomplete catch-up query (D1).**
- *Task:* restartable no-show scan.
- *Incorrect output:* the catch-up query was not wired into the scan, and did not exclude rows with `attendedAt` or `cancelledAt`, so late-attended or cancelled appointments could be marked no-show.
- *Detection:* the adversarial review, then a failing regression test written first.
- *Fix and result:* wired it in and added exclusions; tests pass.

**L3 — Lock ordering/deadlock and PHI in log (D5, D4).**
- *Task:* expiry and booking handlers; outreach logging.
- *Incorrect output:* the expiry and booking paths locked rows in different orders, and one log line held an appointment id (a rule violation).
- *Detection:* review, then tests (and an `OutputCaptureExtension` log test).
- *Fix and result:* a fixed lock order (recovery record, original, booked), a non-blocking lock in expiry that defers the record, and the id removed from the log. Tests pass. Not exhaustively analysed for every deadlock path.

**L4 — Wrong tests written by the AI.**
- *Task:* reliability suite.
- *Incorrect output:* a column named `scan_name` was flagged by the schema's PHI scan, and a version assertion was wrong.
- *Detection:* test failures. *Fix:* corrected the tests without weakening assertions. *Result:* 77 passing at that time.

**L5 — Ambiguous instruction and tool constraints.**
- The user said "fix approved findings" without naming them, so D1–D5 were assumed and the rest flagged. The user must confirm that assumption. Also, Testcontainers was requested but Docker is unavailable, so embedded PostgreSQL (real PostgreSQL, not the same runtime) was used, and the file-create tool was unavailable in entry 2.

L1–L4 are real code or test mistakes; L5 is a process/tooling limitation. Honest caveat: these were found and fixed mainly by the agent's own tests and review; a human has not independently re-reviewed them.

## 5. Reflection: acceleration versus human judgment

**Acceleration.** A working persistence layer, services, secure API, 82 tests and ten documents were produced quickly. The agent was strongest at cross-file edits, running builds and tests, and writing regression tests first. Compile and test feedback caught many errors early.

**Human judgment still required.** The agent had no authority to decide: cancellation windows, consent exceptions, message content, small-cell privacy, retention, emergency-contact disclosure and model governance. These are all open questions in SPEC.md and IMPACT_ANALYSIS.md. Review found real defects the first pass missed, so generated code should never be treated as reviewed. Unfixed items include audit integrity (D2), encryption and TLS (M1), and real consent and integration sources. Nothing here is certified, SPEC.md is not approved, and the local adapters are test doubles.

**Caveats.** Project history supports only Agent Mode as a Copilot product feature. Ask Mode, Inline Chat and Code Review are included above as clearly labeled proposed examples, not claimed usage. The prompt log was updated through Step 19, but missing historical prompts remain unrecoverable.

## 6. Verification checklist

| Requirement | Status |
|---|---|
| ≥6 genuine log entries | **Met** (12 listed; 6 are grouped rows). |
| Agent Mode, Ask Mode, Inline Chat and Code Review documented | **Met as traceability entries**; only Agent Mode is evidenced as used. Ask Mode, Inline Chat and Code Review are marked not evidenced, with proposed examples. |
| ≥4 different features actually used | **Not met by available evidence**: Agent Mode is the only Copilot product feature recorded as used; repository custom instructions are documented separately as project context. |
| 6 scenarios with feature named | Met (section 2). |
| 3 risks in full | Met (3.1–3.3). |
| ≥3 real limitations | Met (L1–L4 are code or test issues; L5 is process). |
