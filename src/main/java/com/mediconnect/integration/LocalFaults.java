package com.mediconnect.integration;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Fault injection shared by the local adapters, for tests and local development. */
final class LocalFaults {

    private final AtomicInteger remaining = new AtomicInteger();
    private final AtomicReference<Boolean> retryable = new AtomicReference<>(true);

    void failNext(int times, boolean retryableFailure) {
        retryable.set(retryableFailure);
        remaining.set(times);
    }

    void reset() {
        remaining.set(0);
    }

    void check(String code) {
        if (remaining.getAndUpdate(n -> n > 0 ? n - 1 : 0) > 0) {
            throw new DeliveryException(code, retryable.get());
        }
    }
}
