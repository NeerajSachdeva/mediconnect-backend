# Scheduler and Background Processing Review

**Assessment date:** 2026-12-09  
**Decision:** Keep background jobs unregistered. `SPEC.md` is still draft, and no production schedule or job-enablement policy is approved. This document describes the current code and operational prerequisites; it does not claim that jobs run automatically.

## Current inventory

Repository search found no `@Scheduled`, `@EnableScheduling`, Quartz, task executor, async worker, startup runner, lifecycle hook, or application-event job registration in production code. `MediConnectApplication` starts Spring Boot only. No scheduling dependency or cron/fixed-delay property is configured. Consequently, Spring scheduling is not enabled and no background task is registered at startup.

| Work | Existing implementation | How it can run today | Automatic registration |
|---|---|---|---|
| No-show scan | `NoShowDetectionServiceImpl.detectNoShows` | Protected `POST /scan/no-shows`; service uses bounded batches, checkpoint persistence, per-clinic lease and row locking. | None. The API request is manually triggered; no cron or background runner invokes it. |
| Outbox delivery | `OutboxDispatcher.dispatchDue` | Callable component method. Claims a bounded batch, commits the claim, calls handlers outside the claim transaction, then acknowledges/retries. | None. The outbox is not polled automatically. |
| Recovery expiry | `RecoveryTrackingServiceImpl.expireRecoveries` | Callable service operation using bounded keyset batches and transactions. | None. No scheduler or endpoint invokes it. |
| Parked inbound-event retry | `RecoveryTrackingServiceImpl.retryParkedEvents` | Callable service operation. A production event adapter/worker is not present. | None. No scheduler or endpoint invokes it. |

There are no cron expressions to validate. No startup registration or scheduler bean exists. No code change enables scheduling.

## Risks and reasons jobs remain disabled

- Without a dispatcher, pending outbox work is not automatically sent; expiry and parked-event retry do not progress automatically.
- Automating the no-show scan applies proposed clinical rules and can mark appointments as no-shows, create recovery records and enqueue outreach. `SPEC.md` states that it is unapproved and leaves relevant clinical/product behavior open.
- Outbox delivery can cause outbound patient communications. Local integration adapters are test doubles; production consent, SMS/push, scheduling and coordinator integrations are not configured. Local mode must not be used as a production delivery mechanism.
- Outbox claims are currently at-least-once, with a configurable `claimTimeout` defaulting to five minutes. Production provider timeouts and idempotency behavior have not been verified.
- The parked-event due query has no claim lease/row locking across workers. The retry path needs due-time revalidation/claim coordination before overlapping or multi-replica execution is enabled; the specification leaves worker multiplicity unresolved.

## Startup verification checklist

Use this checklist to confirm the **current disabled state** during application startup:

- [ ] Confirm `SPEC.md` is still draft and no approved schedule/configuration has been supplied.
- [ ] Confirm there is no production `@EnableScheduling`, `@Scheduled`, Quartz, task executor or startup runner registration.
- [ ] Confirm application startup does not invoke `detectNoShows`, `dispatchDue`, `expireRecoveries` or `retryParkedEvents`.
- [ ] Confirm logs/metrics do not report a scheduled worker as started or healthy; do not treat Spring application startup alone as proof that background work is active.
- [ ] Confirm test/development local adapters are not selected in any production deployment.
- [ ] Confirm the protected manual scan endpoint remains role/scope guarded if manual scanning is intentionally used.

Do not use “scheduler is healthy” as a production readiness signal until a real scheduler or worker has been approved, implemented, and observed executing a controlled test job.

## Dependencies and decisions required before enabling jobs

1. **Approved behavior and cadence:** approve which work is automated, frequency/cadence, timezone, misfire behavior, startup catch-up, maximum run duration, and operational windows. The scan's clinical rules and recovery workflow must be approved first.
2. **Execution model:** choose Spring scheduling in one controlled instance, an external orchestrator, or dedicated worker processes. Define leader election or distributed locking, replicas, overlap behavior, shutdown/drain behavior and health monitoring. Do not rely on a singleton assumption unless deployment enforces it.
3. **Outbox delivery prerequisites:** production SMS/push/scheduling adapters, authoritative consent integration, approved template IDs and slot policy; bounded connection/read timeouts; provider idempotency guarantees; configured claim lease compatible with request deadlines; retries, dead-letter/abandonment handling and alerts.
4. **Parked-event retry safety:** implement and verify row claim/locking or equivalent fencing, recheck `nextAttemptAt` while holding the row lock, and test overlapping workers before multi-worker scheduling.
5. **Expiry and scan operating bounds:** set bounded batch sizes and run limits; validate checkpoint/lease expiry behavior, independent transaction commits, idempotency, and alerting. Define how late attendance and deleted patients affect automated work in the approved spec.
6. **Runtime configuration:** managed database credentials and required secrets; selected scheduler/worker configuration; production integration mode and profile guards; deployment timezone; resource limits; metrics, logs without PHI, alert routes and runbook.
7. **Tests after approval:** add integration tests with a deterministic clock and synthetic records that prove registration and one successful scheduled invocation per approved task, disabled behavior when the feature flag is off, no duplicate execution under overlapping triggers, bounded batch handling, and safe failure/retry behavior. Use mocked external gateways and an embedded/test database; do not call production providers.

## Test status

No scheduler-execution integration tests were added because no job or schedule was approved or implemented. A test that claims scheduled execution while all tasks remain unregistered would give false assurance. Once scheduling policy is approved and jobs are wired, the tests listed above are required before enabling them.

## Evidence

Relevant implementation surfaces: `src/main/java/com/mediconnect/MediConnectApplication.java`, `recovery/NoShowDetectionServiceImpl.java`, `recovery/OutboxDispatcher.java`, `recovery/RecoveryTrackingServiceImpl.java`, `recovery/RecoveryConfiguration.java`, and `pom.xml`. Related policy and deployment evidence: `SPEC.md`, `README.md`, `ARCHITECTURE.md`, and `REVIEW.md`. No production deployment manifest is available, so external schedulers cannot be ruled out or verified outside the repository.
