# IMPACT_ANALYSIS.md — 48-hour second touchpoint and predictive risk feed

Status: analysis only. Nothing in this document is implemented, and nothing here is approved policy. Legal, clinical
and privacy owners must decide the open questions in section 11 before build starts. Effort figures are rough
engineering estimates (±40%), not commitments.

## 1. Requested change

1. **Second touchpoint:** if there is no response to the first outreach within 48 hours, notify the patient's nominated
   emergency contact OR the care coordinator.
2. **Predictive feed:** send missed appointments to a predictive risk model so that high-risk patients get proactive
   outreach.

## 2. Recommendation (summary)

**Phase the scope; do not accept it as one delivery.**

- **Phase 1 (accept, after policy answers):** a 48-hour check that escalates to the **care coordinator only**, using
  the existing care-coordinator port. Emergency-contact notification is **not** built until legal confirms the
  disclosure basis (section 6).
- **Phase 2 (negotiate):** emergency-contact notification, only if legal, clinical and consent owners approve and the
  Patient Records service can supply a verified, purpose-specific consent.
- **Phase 3 (separate project):** the predictive model. It needs governance, a data-protection assessment, a
  fairness review and human oversight that do not exist today. Until then, the only safe step is to define the event
  contract (section 8) and collect nothing new.

Rationale: Phase 1 reuses controls already in the code. Emergency-contact disclosure and model scoring each add a new
disclosure or processing purpose that the current consent model explicitly does not cover (SPEC.md Q16).

## 3. Current workflow (from the actual code)

1. `POST /scan/no-shows` → `NoShowDetectionServiceImpl.detectNoShows`. Per batch (own transaction, checkpoint advanced
   in the same transaction): ended `SCHEDULED` appointments with no attendance or cancellation marker become
   `NO_SHOW`; a `recovery_record` (7-day window) is created; outbox rows `NO_SHOW_DETECTED` and `OUTREACH_REQUESTED`
   are written; a chronic patient (>= 3 in 90 days including the current one) also gets a `care_gap_alert` and a
   `CARE_GAP_RAISED` outbox row.
2. `OutboxDispatcher` → `OutreachRequested` handler → `RecoveryOutreachServiceImpl.initiateRecoveryOutreach`. It
   checks consent on the preferred channel only (`OutreachConsent`: preferred channel plus SMS/push status), reserves a
   priority slot, rechecks consent, sends outside any DB transaction under the key `OUTREACH:<recordId>:<channel>`,
   then sets the recovery `OUTREACHED` and writes `recovery_outreach_timestamp`.
3. `processAppointmentBooking` links a same-patient rebooking (`REBOOKED`). `processAppointmentAttendance` marks the
   original `RECOVERED` only for confirmed attendance on or before `windowEnd`. `expireRecoveries` expires the rest.
4. `CareGapEscalationServiceImpl.escalateCareGap` notifies a coordinator through `CareCoordinatorService`
   (`CareGapNotification`: opaque ids, counts and window, no names or contact data).

**What does not exist today (confirmed):**
- No "response" concept. The system sees only booking and attendance events, not a reply, click or read receipt.
- No 48-hour timer. `OUTREACHED` is set at send time, and no delivery receipt is stored.
- No emergency-contact data or consent. `OutreachConsent` covers the patient's own SMS and push only. The
  `LocalConsentPort` is a test double.
- No scheduler invokes the dispatcher, expiry or parked-event retry; they are called only by tests.
- No risk score, model, model version or provenance, and no machine-learning code of any kind.
- The coordinator route fires only for chronic no-shows. It is not an escalation for an unanswered outreach.
- Local/mock adapters are not production integrations. No real SMS, push, scheduling, coordinator or Patient system
  is connected.

## 4. Data model changes

New or changed fields. PHI class: P = patient-linked data (treat as PHI), O = operational. All need Flyway migrations and
matching JPA declarations (`ddl-auto=validate`). `clinic_id` stays on every new table.

| Table | Field | Type / nullability | Class | Purpose |
|---|---|---|---|---|
| `recovery_outreach` | `delivery_status` | varchar, NOT NULL default `UNKNOWN` | P | Provider outcome (`DELIVERED`, `FAILED`, `UNKNOWN`) |
| `recovery_outreach` | `response_status` | varchar, NOT NULL default `NONE` | P | `NONE`, `REPLIED`, `BOOKED`, `OPTED_OUT` |
| `recovery_outreach` | `responded_at` | timestamptz, null | P | When the response was seen |
| `recovery_record` | `second_touch_due_at` | timestamptz, null | O | First `sent_at` + configured delay (default 48 h is a request, not approved policy) |
| `recovery_record` | `second_touch_status` | varchar, NOT NULL default `NOT_DUE` | O | `NOT_DUE`, `PENDING`, `SENT`, `SUPPRESSED_RESPONDED`, `SUPPRESSED_NO_CONSENT`, `FAILED` |
| `recovery_record` | `second_touch_target` | varchar, null | O | `CARE_COORDINATOR` or `EMERGENCY_CONTACT` |
| `escalation_consent` (new) | `patient_id`, `clinic_id`, `purpose`, `recipient_ref`, `status`, `verified_at`, `verified_by`, `expires_at`, `withdrawn_at`, `source_ref` | mixed; recipient only by reference | P | Verified, purpose-specific consent snapshot; the contact itself stays in Patient Records |
| `escalation_notification` (new) | `recovery_record_id`, `target`, `idempotency_key` (unique), `status`, `provider_ref`, `failure_code`, `attempt_count`, `version` | mixed | P | One row per second-touch attempt (mirrors `recovery_outreach`) |
| `care_gap_alert` | `alert_type` check extended with `NO_RESPONSE_48H` | varchar | O | Reuses the dedupe key `(trigger_appointment_id, alert_type)` |
| `risk_score` (new, Phase 3) | `patient_id`, `clinic_id`, `appointment_id`, `score`, `band`, `model_version`, `feature_set_version`, `scored_at`, `input_event_ids`, `reviewed_by`, `review_outcome` | mixed | P | Score with provenance; `model_version` and input event ids make a score reproducible and auditable |

Not stored: contact numbers, names or message text. The existing design keeps these in the external systems, and this
change should keep that rule.

## 5. Service and API changes

**Phase 1 (coordinator second touch)**
- `RecoveryOutreachService`: on a successful send, set `second_touch_due_at` (new `SecondTouchProperties`, with the
  delay as configuration, not a hard-coded 48).
- New `SecondTouchService.processDueSecondTouches(context, batchSize)`: keyset batch over
  `(second_touch_due_at, id)`, one transaction per batch, same checkpoint pattern as `NoShowDetectionServiceImpl`.
  For each due record, re-check inside the transaction that it is still unresolved (not booked, not expired, no
  opt-out) and write an outbox event `SECOND_TOUCH_REQUESTED` with idempotency key `SECOND_TOUCH:<recordId>`.
- New outbox handler for that event, calling `CareCoordinatorService` outside any transaction, with a new
  `escalateUnansweredOutreach` method (the existing `notifyCareGap` is shaped for chronic alerts).
- New inbound event type `RESPONSE` in `RecoveryTrackingService` (ledger table `inbound_event` already handles
  duplicates, out-of-order events and clinic checks).
- A real scheduler (`@Scheduled` or an external job runner) is needed for the dispatcher, expiry, parked retry and
  the new due-scan. None exists, so this is a prerequisite.
- API: no new patient-facing endpoint is required. Extend `GET /appointments/{id}/recovery` with
  `secondTouchStatus` only (no recipient identity). Add an operator route `POST /scan/second-touches` (ADMIN/SCHEDULER,
  scope `scan:run`, same 401/403 handling) only if a scheduler cannot call the service directly.
- Security configuration: new scope names if a new route is added; default-deny already covers unlisted routes.
- Audit: new `AuditAction` values (`SECOND_TOUCH_DUE`, `SECOND_TOUCH_SENT`, `SECOND_TOUCH_SUPPRESSED`,
  `ESCALATION_CONSENT_DENIED`), each written in the same transaction as the state change (fail closed).

**Phase 2 (emergency contact)**
- `ConsentPort` gains a separate lookup `lookupEscalationConsent(clinicId, patientId, purpose)` returning a verified
  snapshot. Fail closed: unknown, unverified, expired or withdrawn means no send.
- New `EmergencyContactNotifier` port (separate from SMS/push so the data path, template and audit differ). The
  recipient is resolved by the external service from a reference, so this service never holds the number.

**Phase 3 (model)**
- New outbound port `RiskScoringPort` and an outbox event `RISK_SCORING_REQUESTED`; the score comes back as an inbound
  event with the same ledger. A high band creates a work item for a human reviewer, never an automatic message.
- Analytics endpoint unchanged; any fairness reporting is a new admin-only, aggregate-only route.

## 6. Does an emergency-contact designation permit this disclosure?

**Assessment: not established. Do not assume it does.**

- Facts in the repository: the consent model covers the patient's own channels only. SPEC.md Q16 states that
  emergency and care-coordination exceptions and revocation latency are undefined. Nobody has decided that a missed
  appointment reaching an emergency contact is allowed.
- A person being listed as an "emergency contact" usually means "contact them in an emergency". A missed routine or
  follow-up appointment is not obviously an emergency, and the existence of the appointment, the clinic and the
  specialty can themselves reveal health information. Whether the designation covers this purpose depends on the
  jurisdiction, the organisation's policy and the exact wording the patient agreed to. **Legal must decide it.**
- Care coordinator notification differs: it is an internal, treatment-related and operations-related flow inside the
  care team. It still needs an approved basis, but it is much closer to the existing, already-modelled chronic-alert
  path (authorized coordinators per clinic, no contact data in the payload).

Controls required before any emergency-contact send (if approved):

1. **Verified, purpose-specific consent:** an explicit, recorded consent for "missed-appointment notification" to that
   named recipient, with `verified_at`, `verified_by`, source and expiry. A designation without this is not enough.
2. **Minimum necessary content:** a generic message with an approved template id and a callback reference. No
   clinic specialty, appointment date, reason, diagnosis or provider name. Template wording needs clinical and
   legal approval (SPEC.md Q4 is still open).
3. **Withdrawal:** re-check consent immediately before each send (as the outreach path already does for SMS) and on
   every retry. A withdrawal after scheduling suppresses the send (`SUPPRESSED_NO_CONSENT`), is audited, and has a
   defined maximum propagation delay. That delay is an open question.
4. **Cross-clinic authorization:** consent and the recipient are looked up with the record's `clinic_id`. A consent
   granted at one clinic is not valid at another unless policy says so. Every query stays clinic-scoped.
5. **Audit:** each decision (due, sent, suppressed, denied) is recorded with actor, clinic, correlation id and no PHI.
6. **Fail closed and no fallback:** no consent means no send, and the system must not silently switch from the
   emergency contact to another recipient. The "OR" in the request needs a defined rule (section 11).
7. **Patient-facing visibility:** the patient should be told, at consent time, that this can happen. This is a product
   and legal decision.

## 7. Integrations

| Integration | Today | Needed |
|---|---|---|
| Scheduling | `SchedulingService` port; local mock only | Real adapter; booking and attendance events delivered with stable event ids |
| Notification (SMS/push) | `SmsGateway`, `PushGateway`; local mocks | Real provider; delivery receipts and replies as inbound events (needed to define "response") |
| Care coordinator | `CareCoordinatorService`; local mock | Real adapter; new unanswered-outreach case type; authorized-coordinator lookup per clinic |
| Patient Records / consent | Limited Patient CRUD exists; `ConsentPort` is still a local mock | Verified escalation consent, emergency-contact reference, withdrawal events |
| Predictive model | none | Scoring service, feature contract, model registry, reviewer work queue (Phase 3) |
| Scheduler | none | Job runner for the dispatcher, expiry, parked retry and second-touch scan |

## 8. Event idempotency and consistency

- Second touch: key `SECOND_TOUCH:<recordId>`, unique in `outbox_event` and `escalation_notification`. The due-scan
  re-checks the state inside its transaction, and the send runs outside a transaction under the same key as the
  provider idempotency key. Provider honouring of that key is unverified (existing risk R3 in REVIEW.md).
- Race: a response or booking arriving at the same moment as the timer. Both paths lock the recovery record first
  (the order used since review D5) and the handler re-evaluates `second_touch_status` after locking. A late response
  after a sent second touch is recorded; the message cannot be recalled.
- Timer on UTC instants from the injected `Clock`. The 48 hours is an absolute duration from the first successful
  send, not a calendar rule, so DST does not move it. Whether it should pause outside quiet hours is open.
- Withdrawal and opt-out events use the inbound ledger, so duplicates and out-of-order arrivals are handled as today.
- Model: `RISK_SCORING_REQUESTED:<appointmentId>:<featureSetVersion>` as the idempotency key. Scores are append-only
  and tied to a `model_version`; a re-score creates a new row instead of overwriting history.
- Eventual consistency: coordinator state, consent state and score state can lag this service. The design accepts
  that, and each send re-checks consent at send time to bound the harm.

## 9. Predictive model: data minimization, retention, access, governance

- **Minimization:** send only what the model needs, by opaque ids and derived counts (appointment type, lead time,
  weekday, prior no-show count, prior recovery outcomes). No names, contact data, free text or diagnoses. The model
  service resolves nothing more than it is given.
- **Purpose limit:** the missed-appointment feed must not be reused for unrelated purposes (marketing, insurance,
  employment, pricing). That is a governance rule, and technical access controls must enforce it.
- **Retention:** raw feature snapshots and scores need a defined retention limit and deletion path. The current system
  has none for any table (review M4). No retention period is approved; it is an open question.
- **Access:** only a dedicated service identity and named clinical reviewers; scores are not exposed on patient-facing
  routes; every read is audited and clinic-scoped. Cross-clinic model training needs its own legal basis.
- **Governance:** model owner, approved intended use, documented training data and validation, versioned releases,
  rollback, drift monitoring, and a change-approval record. A data-protection impact assessment is needed before
  any patient data leaves this service.
- **Bias and fairness:** missed appointments correlate with transport, work, caregiving, language and disability. A
  model trained on them can penalise exactly the patients with barriers to care. Required: define the fairness
  metrics and protected groups with clinical and ethics input, measure performance by subgroup before launch and on a
  schedule, and treat sensitive attributes carefully (excluding them does not remove proxy bias). Note this service
  holds no demographic data, so fairness measurement itself needs a lawful data source. That is an open question.
- **Human oversight:** a score never triggers contact on its own. A clinician or coordinator reviews high-band cases;
  a patient can opt out of scoring if policy allows; decisions and overrides are audited; the model is advisory.
- **Failure modes:** model down, slow, stale or returning out-of-range values means no score and no outreach change
  (fail safe to the existing workflow). A circuit breaker and a timeout are required. A score failure must never block
  the no-show scan or the first outreach.

## 10. Effort estimate (person-days, ±40%)

| Workstream | Phase | Estimate | Notes |
|---|---|---|---|
| Real scheduler and job wiring (dispatcher, expiry, parked retry) | 1 | 3–5 | Prerequisite; absent today |
| Response and delivery-receipt inbound events, `response_status` | 1 | 6–9 | Depends on provider capabilities |
| Second-touch timer, due-scan, outbox handler, state machine | 1 | 8–12 | Reuses checkpoint and outbox patterns |
| Care-coordinator adapter extension (unanswered-outreach case) | 1 | 3–5 | Plus real adapter work, tracked separately |
| Flyway migrations, entities, repositories (Phase 1 tables) | 1 | 3–4 | |
| API and security changes, error codes, audit actions | 1 | 3–4 | |
| Tests (section 12) | 1 | 8–12 | Includes concurrency and timer tests |
| **Phase 1 subtotal** | | **34–51** | |
| Escalation consent model, port, withdrawal handling | 2 | 8–12 | Blocked on Patient Records service |
| Emergency-contact notifier, template approval workflow | 2 | 6–9 | Blocked on legal decision |
| Tests and consent audit | 2 | 6–9 | |
| **Phase 2 subtotal** | | **20–30** | |
| Model integration port, feature contract, scores table, reviewer queue | 3 | 15–22 | Excludes building the model |
| Governance, DPIA support, fairness evaluation harness | 3 | 15–25 | Mostly non-code and cross-team |
| Tests, monitoring, drift, circuit breaker | 3 | 10–15 | |
| **Phase 3 subtotal** | | **40–62** | Excludes data science, legal and clinical time |

Phase 1 duration is dominated by external dependencies (provider receipts, coordinator system), not by code.

## 11. Open legal, clinical and product questions (not decided here)

1. Does the emergency-contact designation permit disclosure of a missed appointment? Which jurisdiction and
   consent language apply? Is a separate opt-in required?
2. "Emergency contact OR care coordinator": which has priority, can both be used, and what happens when only one
   exists or consent is missing for the chosen one?
3. What counts as a "response"? A reply, a read receipt, a booking, a call, any contact? Is silence after delivery
   different from a delivery failure?
4. Is 48 hours measured from send or from delivery? Does it pause overnight, weekends or holidays? Is it the same for
   every appointment type and urgency?
5. Should a second touch be sent for clinically urgent follow-ups earlier, and who defines urgent?
6. Message wording and minimum content for the emergency contact (SPEC.md Q4 open).
7. Maximum delay for withdrawal to take effect (SPEC.md Q16 open).
8. Retention of second-touch records, scores and feature snapshots (SPEC.md retention question open).
9. May missed-appointment data be used to train or run a predictive model at all? Is patient notice or opt-out
   required? Who owns the model and signs off its intended use?
10. What score threshold is "high risk", and what proactive outreach follows? Is it clinically validated?
11. Fairness metrics, protected attributes, and a lawful source for subgroup evaluation.
12. Is the model run in-house or by a vendor? What contract and data-processing terms apply?
13. Does the care coordinator for a patient exist per clinic, and what is the fallback if none is on duty?

## 12. Tests

**Existing tests affected** (82 pass today): `RecoveryFlowIntegrationTest` (outreach, outbox retry, care-gap tests
that count outbox rows and audit actions will change when new event types and audit actions are added),
`NoShowDetectionIntegrationTest` (outbox row counts per no-show), `ApiSecurityIntegrationTest` (recovery response
whitelist if `secondTouchStatus` is added; any new route), `ReliabilityAndTimeIntegrationTest` (schema scan for
identifier-like columns will flag `recipient_ref` and `source_ref` unless reviewed), and the PHI-in-logs test.
`JwtClaimsValidatorTest` and `AnalyticsCursorTest` are unaffected.

**New tests required**
- **Boundary:** second touch not due at 47:59:59, due at exactly 48:00:00 (configured delay); UTC and DST; clock
  skew; a response at the exact boundary; recovery window ending before the timer.
- **Consent:** no consent, expired consent, unverified consent, wrong purpose, wrong clinic and withdrawn consent all
  send nothing and write an audit event; withdrawal between scheduling and sending suppresses the send; unreadable
  consent source fails closed; no silent fallback to another recipient.
- **Duplicates:** repeated timer scans, duplicate response events, concurrent scans, outbox redelivery and provider
  retry produce one notification; response racing the timer (two-thread test with lock-order assertion).
- **Authorization:** cross-clinic second touch and consent lookups are rejected; non-admin cannot trigger the scan;
  recovery response never includes recipient identity.
- **PHI:** no names, contact data or message text in tables, logs, audit or outbox payloads.
- **Model failure:** timeout, 5xx, malformed score, out-of-range score, stale model version, and model unavailable all
  leave first outreach and the scan unaffected; a high score creates review work only and sends nothing; a score row
  keeps its model version and input event ids; scoring is skipped for patients who opted out.
- **Fairness harness (Phase 3):** a test that the subgroup report is aggregate-only and clinic-scoped.

## 13. Risk matrix

| # | Risk | Likelihood | Impact | Mitigation |
|---|---|---|---|---|
| 1 | Disclosure to an emergency contact without a valid basis (privacy breach) | Medium | High | Phase 2 gated on legal approval; verified purpose-specific consent; fail closed |
| 2 | Message reveals more than the minimum necessary | Medium | High | Approved generic templates only; contract tests on payload fields |
| 3 | Withdrawal not honoured in time | Medium | High | Re-check at send time; defined propagation limit; audit of suppressions |
| 4 | Duplicate second touches (timer, retry, provider) | Medium | Medium | Unique idempotency keys; state re-check under lock; provider key verification |
| 5 | Timer and response race sends an unneeded notice | Medium | Medium | Common lock order; re-evaluate under lock; accept residual and document |
| 6 | "No response" is mis-measured (no receipts) | High | Medium | Receipts and replies as inbound events before enabling; define response (Q3) |
| 7 | Nothing runs the timer (no scheduler exists) | High | High | Scheduler as an explicit Phase 1 prerequisite; health and lag monitoring |
| 8 | Coordinator overload from many escalations | Medium | Medium | Dedupe, batching rules and capacity limits agreed with clinical owners |
| 9 | Biased model disadvantages patients with access barriers | Medium | High | Subgroup evaluation, human review, advisory use only, governance sign-off |
| 10 | Model outage or bad output harms the core flow | Medium | Medium | Async port, timeout, circuit breaker, fail safe to existing workflow |
| 11 | PHI sprawl to the model vendor or feature store | Medium | High | Minimization, DPIA, contract terms, retention limit, audit |
| 12 | Scope or policy defaults treated as approved | Medium | Medium | Keep `[PROPOSED]` markers; require sign-off recorded before enabling flags |
| 13 | Existing open findings worsen the new data (audit bypass D2, no encryption M1, no retention M4) | Medium | High | Close D2, M1, M4 before storing consent or score data |
| 14 | Estimates miss dependency delays (Patient Records, provider, legal) | High | Medium | Phase gates; start with the dependency-free parts |

## 14. Dependencies

- Patient Records service (consent, emergency-contact reference, withdrawal events) — does not exist yet.
- Real SMS/push provider with delivery receipts and inbound replies.
- Real care-coordinator system and a way to resolve authorized coordinators per clinic.
- A scheduler or job runner in the deployment platform.
- Legal, privacy and clinical decisions in section 11; an approved template set.
- Prior fixes: review D2 (audit integrity), M1 (encryption and TLS), M4 (retention/delete) should be addressed before
  new consent or score data is stored.
- Phase 3: model owner, data-science capacity, DPIA, fairness evaluation data, vendor terms if external.

## 15. Rationale for the recommendation

- Phase 1 is deliverable with existing patterns (outbox, inbound ledger, checkpointed batches, coordinator port,
  fail-closed audit) and uses a recipient class that already has an authorization model in the code.
- Emergency-contact disclosure is a different disclosure from anything built so far, and the repository itself records
  that the legal basis is undefined. Negotiate it as a separate, gated phase rather than committing to it.
- The predictive model is a new processing purpose with fairness and oversight obligations that cannot be met by code
  alone. Committing to a date for it now would invite shipping without governance.
- Negotiate scope: accept Phase 1 with the coordinator as the only target, make Phase 2 conditional on a written legal
  decision, and make Phase 3 a separately scoped project.
- Nothing in this analysis certifies compliance with any law or standard, and all estimates and defaults above are
  proposals for human review.
