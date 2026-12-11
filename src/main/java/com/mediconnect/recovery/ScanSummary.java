package com.mediconnect.recovery;

import java.util.UUID;

/** Aggregate result of a scan run. Counts only; no patient or appointment identifiers. */
public record ScanSummary(UUID scanRunId, ScanOutcome outcome, int batches, long scanned, long marked, long skipped,
        long chronicAlerts, boolean hasMore) {
}
