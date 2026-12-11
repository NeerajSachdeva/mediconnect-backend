package com.mediconnect.recovery;

/** Recovery progress of a no-show appointment (SPEC.md section 5.2). */
public enum RecoveryStatus {
    PENDING,
    OUTREACHED,
    REBOOKED,
    ATTENDED,
    EXPIRED
}
