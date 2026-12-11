# Transport Security Assessment

**Assessment date:** 2026-12-09  
**Scope:** Repository-level review of inbound and outbound transport security. This is not a deployment attestation or compliance certification.

## Current posture

| Transport surface | Repository evidence | Status |
|---|---|---|
| Inbound REST API | Spring MVC API secured with stateless bearer-token authentication (`src/main/java/com/mediconnect/security/SecurityConfiguration.java`). No HTTPS listener, secure-channel requirement, or ingress configuration is checked in. | HTTPS enforcement is not established by this repository. A direct application deployment may accept HTTP. External TLS termination and whether the app listener is reachable directly are unknown. |
| PostgreSQL | `spring.datasource.url` is taken directly from `MEDICONNECT_DB_URL` (`src/main/resources/application.properties`). No TLS mode, CA, or certificate/hostname verification setting is enforced in checked-in configuration. | Database transport protection depends on the injected JDBC URL and deployed PostgreSQL configuration; both are unverified. |
| Other outbound HTTP | No `RestTemplate`, `WebClient`, Feign, or other HTTP client configuration/use was found. | No configured outbound HTTP client or certificate trust override was found. |
| Messaging and schedulers | No broker client or scheduled network integration was found. The integration adapters are local implementations/test doubles; the outbox and related state are database-backed. | No repository-configured message-broker transport or scheduled outbound integration. |
| Certificate and trust configuration | No application TLS certificate, custom trust store, trust-all manager, or disabled certificate validation was found. | No TLS client validation behavior can be verified for external services because no external HTTP clients are configured. Database certificate verification remains unspecified. |

## Findings and risks

| Finding | Severity | Current status | Remediation performed |
|---|---|---|---|
| Inbound HTTP is not rejected by application security configuration. | Medium | No HTTPS listener or `requiresSecure` rule is configured. A direct deployment could expose bearer tokens and API traffic over plaintext HTTP. A TLS-terminating ingress may mitigate this, but no ingress configuration or network boundary is present to verify it. | No runtime change. Correct enforcement depends on whether TLS terminates in Spring Boot or at a trusted ingress, and on preventing direct access to the application listener. |
| PostgreSQL TLS and certificate/hostname verification are not enforced by checked-in datasource configuration. | Medium | The application passes the environment-provided JDBC URL through unchanged. The actual URL, TLS mode, trusted CA, and database-side configuration are unavailable. | No runtime change. Requiring `sslmode=verify-full` and configuring trusted CA material must be integrated with the deployment's secret/configuration and certificate lifecycle. |
| No other configured network clients, brokers, or scheduled integrations were identified. | Informational | SMS, push, scheduling, consent, and care-coordinator adapters are local test doubles; no production network adapters are configured. | No change required for an absent transport surface. Review TLS and certificate validation when real adapters are introduced. |

## Changes implemented

- Added this repository-level transport security assessment.
- No application runtime configuration was changed. The ingress termination model, trusted-proxy behavior, database trust-material provisioning, and TLS policy are not defined sufficiently to safely choose redirect/rejection behavior or a certificate configuration.

## Required manual actions

1. Select the inbound TLS model: terminate HTTPS in Spring Boot, or at a trusted ingress/reverse proxy. In either case, restrict network access so clients cannot bypass the TLS boundary and reach an HTTP listener directly.
2. If TLS terminates at a proxy, configure trusted forwarded-header handling only for that known proxy and ensure it overwrites, rather than trusts, client-supplied forwarding headers. Decide whether the API requires HTTP rejection or redirection; do not rely on redirects as the only protection for bearer-token clients.
3. Configure the production PostgreSQL JDBC connection to use TLS with full certificate and hostname verification (for PostgreSQL JDBC, `sslmode=verify-full`) and provide the CA trust material through the deployment's managed configuration. Verify the database server presents the expected certificate and that insecure connections fail.
4. Verify deployed ingress, firewall/network policy, listener exposure, database settings, and certificate issuance/renewal using the actual deployment environment. None of these can be attested from this repository.
5. Before runtime changes, update and approve `SPEC.md` to define the TLS termination model, HTTP behavior, trusted proxy boundaries, database CA provisioning, and local-development profile. It is currently marked draft for human approval.
6. When real HTTP or messaging integrations are added, require TLS, normal certificate/hostname validation, bounded timeouts, and managed trust material; add tests that prove invalid/untrusted certificates fail closed.

## Evidence and limits

The review examined `SecurityConfiguration`, `application.properties`, `pom.xml`, `README.md`, `ARCHITECTURE.md`, and `SPEC.md`, and searched source/configuration for HTTP clients, URLs, schedulers, broker clients, TLS settings, and channel-security rules. Inbound request behavior and source configuration are repository-verifiable; deployed TLS termination, firewall policy, environment-provided JDBC URL, database certificate configuration, and certificate lifecycle are not.

`SPEC.md` requires TLS for the database and interfaces, but is explicitly a draft for human approval. The repository does not establish a production deployment model. Therefore this report does not claim that transport security is compliant or that deployed connections are encrypted.
