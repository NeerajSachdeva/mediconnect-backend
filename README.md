# MediConnect Backend

Backend for the MediConnect Missed Appointment Recovery assessment. This repository is currently a **skeleton**:
the API is documented in [`API.md`](API.md). See [`SPEC.md`](SPEC.md) and [`PROMPTS.md`](PROMPTS.md).

## Stack
Java 21, Spring Boot 3.5.x, Maven, PostgreSQL, Spring Data JPA, Spring Security, Bean Validation, Flyway,
JUnit 5, Mockito, MockMvc (via `spring-boot-starter-test` and `spring-security-test`).

## Layout
`com.mediconnect.{patients,appointments,security,audit,common}` under `src/main/java`; migrations go in
`src/main/resources/db/migration` (Flyway); tests under `src/test/java/com/mediconnect`.

## Prerequisites
- JDK 21 (`java -version`; Maven must run on a JDK 21+)
- Maven 3.9+
- PostgreSQL 14+ for running the app (not needed for compilation)

## Local setup
Tests need no database or Docker: they start an embedded PostgreSQL (zonky) with real Flyway migrations.
To run the application you need your own PostgreSQL and keys:
1. Create a local database and user (use your own credentials; never commit them):
   ```bash
   createdb mediconnect
   ```
2. Export the environment configuration below. The application refuses to start if any variable is missing.
3. Run: `mvn spring-boot:run`

Integration adapters for SMS, push, scheduling, consent and care coordinator exist only as local test doubles
(`mediconnect.integrations.mode=local`). No jobs are registered: the no-show scan is manually triggered through its
protected API, and the outbox dispatcher, recovery expiry and parked-event retry are not automatically run. See
[`SCHEDULER-OPERATIONS.md`](SCHEDULER-OPERATIONS.md) for the current inventory, startup checklist and prerequisites
before enabling background work. Provider interfaces and replacement steps are documented in
[`PROVIDER-INTEGRATIONS.md`](PROVIDER-INTEGRATIONS.md). Local adapters require an explicit `test` or `development`
Spring profile; production adapters are not implemented.

## Environment configuration
| Variable | Purpose |
|----------|---------|
| `MEDICONNECT_DB_URL` | JDBC URL, e.g. `jdbc:postgresql://localhost:5432/mediconnect` |
| `MEDICONNECT_DB_USERNAME` | Database user |
| `MEDICONNECT_DB_PASSWORD` | Database password (inject from a secret store) |
| `MEDICONNECT_JWT_ISSUER` | Expected `iss` claim |
| `MEDICONNECT_JWT_AUDIENCE` | Expected `aud` claim |
| `MEDICONNECT_JWT_PUBLIC_KEY` | Trusted RS256 public key (2048 bits or more) |
| `MEDICONNECT_CURSOR_SECRET` | HMAC secret for analytics cursors (at least 32 characters) |
| `MEDICONNECT_PHI_KEY` | base64 of a 32-byte AES key for patient PHI fields (interim mechanism, see SPEC.md Q10) |

Do not commit `.env` files or keys; they are git-ignored. Flyway owns the schema (`ddl-auto=validate`, migrations V1–V7).

## Build and test
```bash
mvn clean compile     # compile
mvn clean verify      # compile, 114 tests, JaCoCo report in target/site/jacoco
```
This repository's global git config may set an invalid `log.date`; use `git -c log.date=iso log --oneline` if `git log` fails.
