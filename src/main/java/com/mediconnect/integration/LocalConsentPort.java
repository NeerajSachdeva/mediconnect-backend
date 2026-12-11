package com.mediconnect.integration;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Local/mock {@link ConsentPort} for development and tests. Unknown patients get no preference and UNKNOWN consent, so
 * nothing is sent by default. Not for production use; a real consent source is still required.
 */
public class LocalConsentPort implements ConsentPort {

    private static final OutreachConsent NO_CONSENT =
            new OutreachConsent(null, ConsentStatus.UNKNOWN, ConsentStatus.UNKNOWN);

    private final LocalFaults faults = new LocalFaults();
    private final Map<String, OutreachConsent> consents = new ConcurrentHashMap<>();

    @Override
    public OutreachConsent lookup(UUID clinicId, UUID patientId) {
        faults.check("CONSENT_UNAVAILABLE");
        return consents.getOrDefault(key(clinicId, patientId), NO_CONSENT);
    }

    public void set(UUID clinicId, UUID patientId, OutreachConsent consent) {
        consents.put(key(clinicId, patientId), consent);
    }

    public void failNext(int times, boolean retryable) {
        faults.failNext(times, retryable);
    }

    public void reset() {
        faults.reset();
        consents.clear();
    }

    private static String key(UUID clinicId, UUID patientId) {
        return clinicId + ":" + patientId;
    }
}
