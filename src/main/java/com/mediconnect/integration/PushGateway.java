package com.mediconnect.integration;

import java.util.UUID;

/**
 * Push-notification provider port. The adapter resolves the destination from {@code clinicId}/{@code patientId}, so this
 * application never handles device tokens. Must be idempotent on {@code idempotencyKey}. Never called inside a DB
 * transaction.
 *
 * @return opaque provider message reference (no PHI)
 * @throws DeliveryException on failure; retryable for timeouts/outages
 */
public interface PushGateway {

    String send(UUID clinicId, UUID patientId, String idempotencyKey, OutreachMessage message);
}
