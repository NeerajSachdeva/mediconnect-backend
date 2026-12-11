package com.mediconnect.recovery;

/** Publication state of an outbox event. */
public enum OutboxStatus {
    PENDING,
    PUBLISHED,
    FAILED
}
