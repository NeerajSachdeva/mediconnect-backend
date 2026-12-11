package com.mediconnect.integration;

/**
 * Failure of an external interface or of an outbox-driven step. The code is stable and machine-readable; the message
 * must never contain PHI. {@code retryable} tells the outbox dispatcher whether another attempt can help.
 */
public class DeliveryException extends RuntimeException {

    private final String code;
    private final boolean retryable;

    public DeliveryException(String code, boolean retryable) {
        this(code, retryable, null);
    }

    public DeliveryException(String code, boolean retryable, Throwable cause) {
        super(code, cause);
        this.code = code;
        this.retryable = retryable;
    }

    public String getCode() {
        return code;
    }

    public boolean isRetryable() {
        return retryable;
    }
}
