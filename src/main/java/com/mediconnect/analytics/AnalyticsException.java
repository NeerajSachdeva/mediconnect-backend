package com.mediconnect.analytics;

/** Rejected analytics request: ACCESS_DENIED, INVALID_LIMIT, INVALID_DATE_RANGE or INVALID_CURSOR. */
public class AnalyticsException extends RuntimeException {

    private final String code;

    public AnalyticsException(String code) {
        super(code);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
