package com.mediconnect.patients;

import java.util.Objects;
import java.util.UUID;

/** Caller identity taken only from the validated JWT; the clinic is never taken from request input. */
public record PatientContext(UUID clinicId, String actorId, String actorRole, UUID correlationId) {

    public PatientContext {
        Objects.requireNonNull(clinicId, "clinicId");
        Objects.requireNonNull(actorId, "actorId");
        Objects.requireNonNull(actorRole, "actorRole");
        Objects.requireNonNull(correlationId, "correlationId");
    }
}
