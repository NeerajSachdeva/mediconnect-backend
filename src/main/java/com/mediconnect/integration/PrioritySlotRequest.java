package com.mediconnect.integration;

import java.time.Instant;
import java.util.UUID;

/** Request for a priority re-booking slot that must be usable no later than {@code notAfter}. */
public record PrioritySlotRequest(UUID clinicId, UUID patientId, UUID missedAppointmentId, Instant notAfter,
        String idempotencyKey) {
}
