package com.mediconnect.recovery;

/** Another worker holds a valid lease for this clinic scan. */
public class ScanAlreadyRunningException extends NoShowScanException {

    public ScanAlreadyRunningException() {
        super("SCAN_ALREADY_RUNNING", "A scan is already running for this clinic", null);
    }
}
