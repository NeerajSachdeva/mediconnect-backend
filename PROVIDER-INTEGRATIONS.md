# Provider Integration Inventory and Replacement Guide

**Status:** Provider contracts exist, but no production adapters are implemented. The current local adapters are synthetic in-memory implementations for tests and explicitly selected development use only. Do not enable patient-facing delivery in production until real adapters and consent behavior have been approved, implemented, and verified.

## Provider inventory

| Provider | Current implementation | Intended production equivalent |
|---|---|---|
| SMS delivery (`SmsGateway`) | `LocalSmsGateway` delegates to `LocalMessageGateway`, which stores synthetic sends in memory and deduplicates by idempotency key. Tests also use Mockito mocks. | A vendor-specific `SmsGateway` adapter that resolves the destination from `(clinicId, patientId)` through an approved protected source, sends only approved template references/minimum parameters over TLS, applies bounded timeouts, and honors stable idempotency keys. No vendor is selected here. |
| Push delivery (`PushGateway`) | `LocalPushGateway` uses the same in-memory `LocalMessageGateway`; no device token or message leaves the process. Tests also use Mockito mocks. | A vendor-specific `PushGateway` adapter that resolves a protected device destination without exposing tokens to the recovery workflow, sends approved minimal content over TLS, applies bounded timeouts, and honors stable idempotency keys. No vendor is selected here. |
| Priority scheduling (`SchedulingService`) | `LocalSchedulingService` synthesizes slot references, supports in-memory failure injection and release tracking; it does not reserve a real appointment slot. | An adapter to the authoritative scheduling system with atomic/idempotent reservation and release, clinic/resource authorization, bounded timeouts and safe handling of unavailable/no-slot outcomes. The slot qualification policy remains open in `SPEC.md` Q5. |
| Consent (`ConsentPort`) | `LocalConsentPort` is an in-memory test/development source. Unknown patients return `UNKNOWN`; it is not authoritative. | An adapter to the approved consent system of record with clinic-scoped lookup, purpose/channel status, freshness and revocation semantics. It must fail closed on unavailable or unverified consent. The source and policy remain open in `SPEC.md` Q16. |
| Care coordination (`CareCoordinatorService`) | `LocalCareCoordinatorService` stores synthetic notifications in memory and only accepts clinics explicitly authorized in that test instance. | An adapter to the authorized care-coordination workflow that verifies clinic-recipient authorization, sends minimum-necessary information, supports idempotency and returns an opaque case reference. No vendor or workflow is selected. |
| Clinical audit (`AuditSink`) | `JpaAuditSink` persists audit events in the application database; it is a real repository implementation, not a local fake or external provider adapter. Unit tests may mock `AuditSink`. | Keep the fail-closed audit contract and provide the approved access-controlled, separately governed audit storage/role model. Any external audit adapter must preserve transactional/failure semantics from the approved specification. |
| Booking and attendance event source | No production inbound event adapter is present. `BookingEvent` and `AttendanceEvent` are processed through internal use-case methods; integration tests call them directly with synthetic events. | An authenticated event consumer/adapter for the authoritative scheduling/EHR source, with event identity, clinic/patient consistency checks, replay protection, bounded retry and safe parking of out-of-order events. The source of truth is open in `SPEC.md` Q17. |

`OutboxDispatcher` and the outbox writer are internal delivery mechanisms, not provider implementations. They do not themselves connect to SMS, push, scheduling or coordinator vendors.

## Separation by runtime

### Tests

- Unit tests may use Mockito mocks at the provider interfaces.
- Integration tests may use the `Local*` adapters for deterministic state, fault injection and idempotency behavior.
- `LocalIntegrationConfiguration` now registers these adapters only when `mediconnect.integrations.mode=local` **and** the active Spring profile is `test` or `development`.
- Integration test classes explicitly activate the `test` profile.

### Development

Start with both the `development` profile and local mode explicitly selected, for example:

```text
SPRING_PROFILES_ACTIVE=development
MEDICONNECT_INTEGRATIONS_MODE=local
```

These are simulated adapters only. They do not deliver communications, establish real consent, reserve real slots, or create a case in a coordinator system. Use synthetic data.

### Production

- There are currently **no production provider implementations**. The production integration profile must supply Spring beans implementing `SmsGateway`, `PushGateway`, `SchedulingService`, `ConsentPort` and `CareCoordinatorService`. Without them, required constructor injection fails application startup rather than silently registering local fakes.
- `LocalIntegrationConfiguration` excludes the `production` profile, even if a deployment mistakenly sets `MEDICONNECT_INTEGRATIONS_MODE=local`. A regression test verifies that exclusion.
- Implement each vendor adapter in a provider-specific module/configuration, register it only for the production deployment, and externalize vendor endpoints, credential references, trust material, timeouts and retry settings through managed configuration/secrets. Do not put credentials in source, logs, examples or ordinary properties files.
- The mode property is not a vendor selector and does not create production beans. Adding a production provider requires a reviewed implementation and wiring module; this repository intentionally does not choose vendors, consent policy, notification content or scheduling behavior.
- Do not enable `OutboxDispatcher` or any future scheduler until approved message templates/slot policy, real consent, provider idempotency, timeout/lease behavior and monitoring are in place.

## Contract and replacement steps

The existing Java interfaces are the provider seams; no additional pass-through abstraction is needed. Their contracts already specify clinic/patient lookup keys, idempotency, opaque return references, consent fail-closed behavior and that outbound calls occur outside database transactions.

1. Obtain product/clinical/security approval for the relevant `SPEC.md` sections: provider source, consent semantics, approved templates and minimum payloads, slot behavior, event source, timeout/retry behavior and data retention.
2. Select the authoritative provider and security model. Document TLS/certificate verification, managed credentials, PHI handling, idempotency scope/retention, rate limits and outage behavior.
3. Implement an adapter for the existing interface. Keep vendor-specific request/response types inside that adapter; never expose tokens, phone numbers, provider credentials or vendor payloads to unrelated application layers.
4. Bind configuration using provider-specific prefixes and externally injected secret references. Validate required configuration at startup; fail closed if a production adapter or required trust configuration is absent.
5. Add adapter tests for authorization/clinic scoping, idempotent retry, timeout and permanent/transient failure mapping, consent outage behavior, no sensitive logging, and certificate validation. Use mocked transports and synthetic payloads; do not call production services in tests.
6. Register provider beans under a deliberate production profile. Verify that `test`/`development` configurations use only local adapters, production configuration does not instantiate any `Local*` adapter, and startup fails if required production adapters are missing.
7. Verify deployment startup, TLS, secret injection, health checks, alerts and provider idempotency with approved non-production accounts before enabling background/outbox delivery.

## Verification performed

`LocalIntegrationConfigurationTest` verifies local adapters require explicit local mode plus a `test` or `development` profile, are absent in the `production` profile, and are not registered when mode is unset. No real providers are available in this repository; none were called or represented by fake production implementations.
