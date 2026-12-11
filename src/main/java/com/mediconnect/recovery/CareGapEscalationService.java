package com.mediconnect.recovery;

import java.util.UUID;

/** Delivery of chronic no-show care-gap alerts to an authorized care coordinator (SPEC.md 5.6). */
public interface CareGapEscalationService {

    /**
     * Delivers the alert raised for {@code triggerAppointmentId} once. Repeats return ALREADY_ESCALATED. A second alert
     * for a patient who already has a delivered or acknowledged alert inside the chronic window is suppressed (an
     * unapproved assumption, SPEC.md open question 18). The coordinator call happens outside any transaction.
     *
     * @throws com.mediconnect.integration.DeliveryException when the coordinator could not be reached or the clinic has
     *         no authorized coordinator
     */
    CareGapEscalationResult escalateCareGap(ScanContext context, UUID triggerAppointmentId);

    /** Marks the alert DELIVERY_FAILED after retries are exhausted so it is visible, not silently lost. */
    void markDeliveryFailed(ScanContext context, UUID triggerAppointmentId);
}
