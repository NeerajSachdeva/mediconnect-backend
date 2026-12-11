package com.mediconnect.recovery;

/** The caller's role may not run scans. */
public class ScanAccessDeniedException extends NoShowScanException {

    public ScanAccessDeniedException() {
        super("FORBIDDEN_ROLE", "Role is not permitted to run scans", null);
    }
}
