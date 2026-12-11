package com.mediconnect.patients;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** Service-layer read model of a patient. The clinic id and deletion marker are intentionally not exposed. */
public record PatientView(UUID id, String givenName, String familyName, LocalDate dateOfBirth, String phoneNumber,
        Instant createdAt, Instant updatedAt, long version) {

    static PatientView from(Patient p) {
        return new PatientView(p.getId(), p.getGivenName(), p.getFamilyName(), p.getDateOfBirth(),
                p.getPhoneNumber(), p.getCreatedAt(), p.getUpdatedAt(), p.getVersion());
    }
}
