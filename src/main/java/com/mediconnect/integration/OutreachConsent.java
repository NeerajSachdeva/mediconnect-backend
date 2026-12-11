package com.mediconnect.integration;

import com.mediconnect.recovery.OutreachChannel;

/**
 * Snapshot of a patient's contact preference and consent. {@code preferredChannel} is null when the patient has no
 * contact preference. Consent legal basis and exceptions are undefined (SPEC.md open question 16): the service
 * therefore only ever contacts on the preferred channel with an explicit GRANTED.
 */
public record OutreachConsent(OutreachChannel preferredChannel, ConsentStatus sms, ConsentStatus push) {

    public ConsentStatus statusFor(OutreachChannel channel) {
        return channel == OutreachChannel.SMS ? sms : push;
    }
}
