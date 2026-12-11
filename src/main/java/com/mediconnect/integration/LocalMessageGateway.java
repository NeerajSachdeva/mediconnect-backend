package com.mediconnect.integration;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * In-memory stand-in for SMS/push providers where real credentials are unavailable. Honors the idempotency key like
 * a real provider (a repeated key returns the original reference and is not "sent" twice). Stores nothing but ids.
 */
public abstract class LocalMessageGateway {

    private final String prefix;
    private final LocalFaults faults = new LocalFaults();
    private final Map<String, String> byKey = new ConcurrentHashMap<>();
    private final List<SentMessage> sent = new CopyOnWriteArrayList<>();

    LocalMessageGateway(String prefix) {
        this.prefix = prefix;
    }

    /** A message accepted by the local provider. */
    public record SentMessage(UUID clinicId, UUID patientId, String idempotencyKey, OutreachMessage message) {
    }

    String doSend(UUID clinicId, UUID patientId, String idempotencyKey, OutreachMessage message) {
        faults.check("PROVIDER_UNAVAILABLE");
        return byKey.computeIfAbsent(idempotencyKey, key -> {
            sent.add(new SentMessage(clinicId, patientId, key, message));
            return prefix + "-" + UUID.randomUUID();
        });
    }

    public List<SentMessage> sentMessages() {
        return List.copyOf(sent);
    }

    public void failNext(int times, boolean retryable) {
        faults.failNext(times, retryable);
    }

    public void reset() {
        faults.reset();
        byKey.clear();
        sent.clear();
    }
}
