package com.mediconnect.api;

import com.mediconnect.recovery.ScanOutcome;
import com.mediconnect.recovery.ScanSummary;
import java.util.UUID;

/** Structured scan result: counts and a run id only. {@code hasMore} means another call resumes the scan. */
public record ScanResponse(UUID scanRunId, ScanOutcome status, int batches, long scanned, long marked, long skipped,
        long chronicAlerts, boolean hasMore) {

    static ScanResponse from(ScanSummary summary) {
        return new ScanResponse(summary.scanRunId(), summary.outcome(), summary.batches(), summary.scanned(),
                summary.marked(), summary.skipped(), summary.chronicAlerts(), summary.hasMore());
    }
}
