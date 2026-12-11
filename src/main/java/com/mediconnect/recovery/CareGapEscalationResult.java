package com.mediconnect.recovery;

/** Outcome of a care-gap escalation that did not fail. */
public enum CareGapEscalationResult {
    ESCALATED,
    ALREADY_ESCALATED,
    SUPPRESSED_DUPLICATE
}
