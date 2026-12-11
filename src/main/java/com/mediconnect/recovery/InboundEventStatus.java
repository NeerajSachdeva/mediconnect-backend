package com.mediconnect.recovery;

/** Processing state of an inbound event. PROCESSED, REJECTED and ABANDONED are terminal. */
public enum InboundEventStatus {
    PROCESSED,
    PARKED,
    REJECTED,
    ABANDONED
}
