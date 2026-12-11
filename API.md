# MediConnect API

All routes require `Authorization: Bearer <RS256 JWT>`. Claims `iss`, `aud`, `sub`, `exp`, `iat`, `nbf`, `clinic_id`,
`role` and `scope` are required; the clinic is taken **only** from the token. Every other route is denied. JSON bodies
are whitelisted DTOs and unknown fields return `400 VALIDATION_ERROR`. All errors use
`{"code","message","correlationId","timestamp"}` with no stack traces or PHI. Data in examples is synthetic.

| Method and path | Roles | Scope | Notes |
|---|---|---|---|
| `POST /scan/no-shows` | ADMIN, SCHEDULER | `scan:run` | body `{batchSize, maxBatches}`; resumes from the server checkpoint |
| `GET /appointments/{id}/recovery` | CLINICIAN (assigned), PATIENT (own) | `recovery:read` | resource-level check in the service |
| `GET /analytics/no-shows` | ADMIN | `analytics:read` | `from`, `to`, `limit`, `cursor` -> `nextCursor`, `hasMore` |
| `POST /patients` | ADMIN | `patient:write` | creates in the token's clinic; `201` + `Location` |
| `GET /patients/{id}` | ADMIN; PATIENT (own id); CLINICIAN (treating) | `patient:read` | see authorization below |
| `PUT /patients/{id}` | ADMIN | `patient:write` | full replacement; requires `version` |
| `DELETE /patients/{id}` | ADMIN | `patient:write` | soft delete; `204` |

## Patient resource

Request (`POST`; `PUT` adds `"version": <number from the last read>`):
```json
{"givenName":"Testy","familyName":"Synthetic","dateOfBirth":"1990-01-02","phoneNumber":"+15550000001"}
```
Validation: `givenName` and `familyName` non-blank, at most 100 characters; `dateOfBirth` required and in the past;
`phoneNumber` optional, E.164 (`+` and 7 to 15 digits). `id`, `clinicId`, `deletedAt`, timestamps and `version` (on
create) are rejected as unknown fields.

Response (`201` / `200`):
```json
{"id":"0b9f1c1e-0000-4000-8000-000000000001","givenName":"Testy","familyName":"Synthetic",
 "dateOfBirth":"1990-01-02","phoneNumber":"+15550000001","createdAt":"2026-03-01T12:00:00Z",
 "updatedAt":"2026-03-01T12:00:00Z","version":0}
```
`clinicId` and `deletedAt` are never returned.

| Status | Code | When |
|---|---|---|
| 400 | `VALIDATION_ERROR` | invalid body, unknown field, bad UUID |
| 401 | `AUTH_TOKEN_MISSING`, `AUTH_TOKEN_INVALID`, `AUTH_TOKEN_EXPIRED`, `AUTH_TOKEN_NOT_YET_VALID`, `AUTH_CLAIMS_MISSING` | authentication failure |
| 403 | `ACCESS_DENIED` | wrong role or scope; PATIENT not own record; CLINICIAN not treating; other clinic (non-admin); deleted or unknown id (non-admin) |
| 404 | `PATIENT_NOT_FOUND` | ADMIN only: unknown, deleted or other-clinic id |
| 409 | `PATIENT_VERSION_CONFLICT` | `version` is stale |
| 409 | `STALE_STATE` | concurrent write detected at commit |

Authorization and behaviour:
- A PATIENT may read only the record whose id equals the token `sub` (assumption pending SPEC.md question 9).
- A CLINICIAN may read a patient only if an appointment exists with that provider (`sub`) and patient in the token's
  clinic (assumption, not an approved policy).
- Deleted patients are excluded from every read; deleting again returns 404. The row is kept (`deleted_at`).
- Direct identifiers (names, date of birth, phone) are stored encrypted (AES-256-GCM, key from `MEDICONNECT_PHI_KEY`).
- Every create, read, update, delete, denial and not-found is written to the audit trail with actor, clinic, resource id
  and correlation id (no PHI).
- No list or search endpoint exists. Any future list must use a bounded cursor with `nextCursor` and `hasMore`.
