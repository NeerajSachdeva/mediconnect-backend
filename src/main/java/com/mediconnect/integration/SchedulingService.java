package com.mediconnect.integration;

import java.util.Optional;
import java.util.UUID;

/**
 * Scheduling system port. Priority-slot policy (who qualifies, hold time) is an open question (SPEC.md Q5) and is
 * owned by the scheduling system. Must be idempotent on the request key. Never called inside a DB transaction.
 */
public interface SchedulingService {

    /** @return an opaque slot reference, or empty when no priority slot is available */
    Optional<String> reservePrioritySlot(PrioritySlotRequest request);

    void releaseSlot(UUID clinicId, String slotRef);
}
