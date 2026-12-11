package com.mediconnect.integration;

import java.time.Instant;
import java.util.UUID;

/** Minimum data a care coordinator needs to open a case: opaque ids and counts, no names or contact data. */
public record CareGapNotification(UUID alertId, UUID clinicId, UUID patientId, int noShowCount, Instant windowStart,
        Instant windowEnd, String idempotencyKey) {
}
