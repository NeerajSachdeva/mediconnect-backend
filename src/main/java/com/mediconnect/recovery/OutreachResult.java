package com.mediconnect.recovery;

/** Outcome of an outreach attempt that did not fail. */
public enum OutreachResult {
    SENT,
    ALREADY_SENT,
    SKIPPED_NO_CONSENT,
    NOT_ELIGIBLE
}
