package com.mediconnect.recovery;

/** Request parameters are outside the configured bounds (for example batch size). */
public class InvalidScanRequestException extends NoShowScanException {

    public InvalidScanRequestException(String message) {
        super("VALIDATION_ERROR", message, null);
    }
}
