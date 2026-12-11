package com.mediconnect.integration;

import java.util.UUID;

/**
 * Source of patient contact consent (the future Patient module). Must be clinic-scoped and fail closed: unknown
 * patients or unreadable consent are reported as a {@link DeliveryException} or as UNKNOWN, never as GRANTED.
 */
public interface ConsentPort {

    OutreachConsent lookup(UUID clinicId, UUID patientId);
}
