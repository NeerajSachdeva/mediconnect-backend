package com.mediconnect.recovery;

/** How a scan run ended. */
public enum ScanOutcome {
    /** Everything eligible was processed and the cursor was reset for the next full pass. */
    COMPLETED,
    /** Stopped at the batch limit; the cursor is retained and the next run resumes after it. */
    PARTIAL,
    /** Stopped after repeated batch failures; the cursor is retained at the last committed batch. */
    FAILED
}
