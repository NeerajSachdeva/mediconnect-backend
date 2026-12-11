package com.mediconnect.recovery;

/** Base of scan failures; carries a stable machine-readable code and never a message containing PHI. */
public abstract class NoShowScanException extends RuntimeException {

    private final String code;

    protected NoShowScanException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
