package com.mediconnect.integration;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Local/mock {@link CareCoordinatorService}. Fails closed: a clinic with no registered (authorized) coordinator gets
 * a non-retryable failure. Not for production use.
 */
public class LocalCareCoordinatorService implements CareCoordinatorService {

    private final LocalFaults faults = new LocalFaults();
    private final Set<UUID> authorizedClinics = ConcurrentHashMap.newKeySet();
    private final Map<String, String> byKey = new ConcurrentHashMap<>();
    private final List<CareGapNotification> delivered = new CopyOnWriteArrayList<>();

    @Override
    public String notifyCareGap(CareGapNotification notification) {
        faults.check("PROVIDER_UNAVAILABLE");
        if (!authorizedClinics.contains(notification.clinicId())) {
            throw new DeliveryException("NO_AUTHORIZED_COORDINATOR", false);
        }
        return byKey.computeIfAbsent(notification.idempotencyKey(), key -> {
            delivered.add(notification);
            return "local-case-" + UUID.randomUUID();
        });
    }

    public void authorizeClinic(UUID clinicId) {
        authorizedClinics.add(clinicId);
    }

    public List<CareGapNotification> delivered() {
        return List.copyOf(delivered);
    }

    public void failNext(int times, boolean retryable) {
        faults.failNext(times, retryable);
    }

    public void reset() {
        faults.reset();
        authorizedClinics.clear();
        byKey.clear();
        delivered.clear();
    }
}
