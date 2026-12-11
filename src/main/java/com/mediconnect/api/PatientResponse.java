package com.mediconnect.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Explicit response body. The clinic id and deletion marker are never returned. */
public record PatientResponse(UUID id, String givenName, String familyName, LocalDate dateOfBirth, String phoneNumber,
        Instant createdAt, Instant updatedAt, long version) {
}
