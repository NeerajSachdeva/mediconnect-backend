package com.mediconnect.integration;

import java.util.UUID;

/**
 * SMS provider port. The adapter resolves the destination from {@code clinicId}/{@code patientId}, so this
 * application never handles phone numbers. Must be idempotent on {@code idempotencyKey}. Never called inside a DB
 * transaction.
 *
 * @return opaque provider message reference (no PHI)
 * @throws DeliveryException on failure; retryable for timeouts/outages
 */
public interface SmsGateway {

    String send(UUID clinicId, UUID patientId, String idempotencyKey, OutreachMessage message);
}
