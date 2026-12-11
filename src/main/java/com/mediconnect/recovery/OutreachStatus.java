package com.mediconnect.recovery;

/** Delivery state of one outreach attempt. */
public enum OutreachStatus {
    QUEUED,
    SENT,
    FAILED,
    SKIPPED_NO_CONSENT
}
