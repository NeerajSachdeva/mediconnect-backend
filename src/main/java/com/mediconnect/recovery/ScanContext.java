package com.mediconnect.recovery;

import java.util.Objects;
import java.util.UUID;

/**
 * Caller identity for a scan. {@code clinicId}, {@code actorId} and {@code actorRole} must be taken from the validated
 * JWT by the (future) controller, never from request input. The correlation id must be opaque and non-identifying.
 */
public record ScanContext(UUID clinicId, String actorId, String actorRole, UUID correlationId) {

    public ScanContext {
        Objects.requireNonNull(clinicId, "clinicId");
        Objects.requireNonNull(actorId, "actorId");
        Objects.requireNonNull(actorRole, "actorRole");
        Objects.requireNonNull(correlationId, "correlationId");
        if (actorId.isBlank() || actorId.length() > 100 || actorRole.isBlank() || actorRole.length() > 30) {
            throw new InvalidScanRequestException("Invalid actor");
        }
    }

    /** Context for background work (outbox handlers, inbound system events). The correlation id is the trigger's id. */
    public static ScanContext system(UUID clinicId, UUID correlationId) {
        return new ScanContext(clinicId, "system", "SYSTEM", correlationId);
    }
}
