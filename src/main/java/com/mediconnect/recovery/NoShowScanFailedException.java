package com.mediconnect.recovery;

/**
 * The scan stopped after repeated batch failures. Earlier batches stay committed and the checkpoint points after the
 * last of them, so a new run resumes there. The cause is for operators only and must not be returned to clients.
 */
public class NoShowScanFailedException extends NoShowScanException {

    private final transient ScanSummary summary;

    public NoShowScanFailedException(ScanSummary summary, Throwable cause) {
        super("SCAN_FAILED", "No-show scan failed", cause);
        this.summary = summary;
    }

    public ScanSummary getSummary() {
        return summary;
    }
}
