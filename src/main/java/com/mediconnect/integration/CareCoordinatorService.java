package com.mediconnect.integration;

/**
 * Care-coordinator port. Contract: deliver only to coordinators authorized for {@code clinicId}; if none exists,
 * throw a non-retryable {@link DeliveryException}. Must be idempotent on the notification key. Never called inside
 * a DB transaction.
 *
 * @return opaque coordinator case reference
 */
public interface CareCoordinatorService {

    String notifyCareGap(CareGapNotification notification);
}
