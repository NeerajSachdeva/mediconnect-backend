package com.mediconnect.recovery;

/** The caller's lease expired or was taken over; the current batch was rolled back. */
public class ScanLeaseLostException extends NoShowScanException {

    public ScanLeaseLostException() {
        super("SCAN_LEASE_LOST", "Scan lease lost", null);
    }
}
