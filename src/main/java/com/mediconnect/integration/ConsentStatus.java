package com.mediconnect.integration;

/** Consent state for one channel. Anything other than GRANTED means "do not contact". */
public enum ConsentStatus {
    GRANTED,
    REVOKED,
    UNKNOWN
}
