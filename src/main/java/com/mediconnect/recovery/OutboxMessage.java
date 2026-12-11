package com.mediconnect.recovery;

import java.util.Map;
import java.util.UUID;

/** A claimed outbox event handed to a handler. {@code attempt} counts this delivery (1 = first). */
public record OutboxMessage(UUID id, String eventType, UUID aggregateId, Map<String, Object> payload,
        String idempotencyKey, int attempt) {

    UUID uuid(String field) {
        Object value = payload.get(field);
        if (value == null) {
            throw new com.mediconnect.integration.DeliveryException("INVALID_OUTBOX_PAYLOAD", false);
        }
        try {
            return UUID.fromString(value.toString());
        } catch (IllegalArgumentException e) {
            throw new com.mediconnect.integration.DeliveryException("INVALID_OUTBOX_PAYLOAD", false, e);
        }
    }

    String text(String field) {
        Object value = payload.get(field);
        if (value == null) {
            throw new com.mediconnect.integration.DeliveryException("INVALID_OUTBOX_PAYLOAD", false);
        }
        return value.toString();
    }
}
