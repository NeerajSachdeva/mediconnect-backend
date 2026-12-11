package com.mediconnect.integration;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Local/mock {@link SchedulingService}. Slots are available unless disabled. Not for production use. */
public class LocalSchedulingService implements SchedulingService {

    private final LocalFaults faults = new LocalFaults();
    private final Map<String, String> byKey = new ConcurrentHashMap<>();
    private final Set<String> released = ConcurrentHashMap.newKeySet();
    private volatile boolean slotsAvailable = true;

    @Override
    public Optional<String> reservePrioritySlot(PrioritySlotRequest request) {
        faults.check("PROVIDER_UNAVAILABLE");
        if (!slotsAvailable) {
            return Optional.empty();
        }
        return Optional.of(byKey.computeIfAbsent(request.idempotencyKey(), key -> "local-slot-" + UUID.randomUUID()));
    }

    @Override
    public void releaseSlot(UUID clinicId, String slotRef) {
        faults.check("PROVIDER_UNAVAILABLE");
        released.add(slotRef);
    }

    public void setSlotsAvailable(boolean available) {
        this.slotsAvailable = available;
    }

    public int reservedCount() {
        return byKey.size();
    }

    public Set<String> releasedSlots() {
        return Set.copyOf(released);
    }

    public void failNext(int times, boolean retryable) {
        faults.failNext(times, retryable);
    }

    public void reset() {
        faults.reset();
        byKey.clear();
        released.clear();
        slotsAvailable = true;
    }
}
