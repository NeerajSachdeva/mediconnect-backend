package com.mediconnect.recovery;

import com.mediconnect.integration.DeliveryException;
import java.util.UUID;

/** Consent-gated recovery outreach for one no-show (SPEC.md 5.5). */
public interface RecoveryOutreachService {

    /**
     * Sends the approved outreach on the patient's preferred channel if, and only if, that channel's consent is GRANTED
     * (checked again immediately before sending). Reserves a priority slot first. Idempotent: repeating the call after
     * success returns ALREADY_SENT, and the stable provider idempotency key prevents a second message after a crash.
     * No external call happens inside a database transaction.
     *
     * @throws DeliveryException when consent/slot/provider failed; the failure is recorded and {@code retryable} says
     *         whether the outbox may retry
     * @throws RecoveryException on authorization failure or an unknown appointment/recovery
     */
    OutreachResult initiateRecoveryOutreach(ScanContext context, UUID appointmentId);

    /** Records that retries are exhausted: queued outreach becomes FAILED and a held priority slot is released. */
    void recordOutreachAbandoned(ScanContext context, UUID appointmentId, String failureCode);
}
