package com.mediconnect.integration;

import java.util.UUID;

/** Local/mock {@link SmsGateway}; see {@link LocalMessageGateway}. Not for production use. */
public class LocalSmsGateway extends LocalMessageGateway implements SmsGateway {

    public LocalSmsGateway() {
        super("local-sms");
    }

    @Override
    public String send(UUID clinicId, UUID patientId, String idempotencyKey, OutreachMessage message) {
        return doSend(clinicId, patientId, idempotencyKey, message);
    }
}
