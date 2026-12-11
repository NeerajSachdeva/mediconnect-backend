package com.mediconnect.integration;

import java.util.UUID;

/** Local/mock {@link PushGateway}; see {@link LocalMessageGateway}. Not for production use. */
public class LocalPushGateway extends LocalMessageGateway implements PushGateway {

    public LocalPushGateway() {
        super("local-push");
    }

    @Override
    public String send(UUID clinicId, UUID patientId, String idempotencyKey, OutreachMessage message) {
        return doSend(clinicId, patientId, idempotencyKey, message);
    }
}
