package com.mediconnect.recovery;

import java.time.Instant;
import java.util.UUID;

/** Check-in or encounter confirmation for {@code appointmentId}. Only {@code confirmed} attendance counts. */
public record AttendanceEvent(UUID eventId, UUID clinicId, UUID patientId, UUID appointmentId, Instant attendedAt,
        boolean confirmed) {
}
