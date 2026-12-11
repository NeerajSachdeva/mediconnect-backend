package com.mediconnect.recovery;

/**
 * Handles one outbox event type. Called by the dispatcher with NO database transaction open, so handlers may call
 * external systems; they must be idempotent because delivery is at-least-once.
 */
public interface OutboxEventHandler {

    String eventType();

    /** @throws com.mediconnect.integration.DeliveryException with {@code retryable} deciding whether to retry */
    void handle(OutboxMessage message);

    /** Called once when the event is given up on (permanent failure or attempts exhausted). */
    default void onRetriesExhausted(OutboxMessage message, String failureCode) {
    }
}
