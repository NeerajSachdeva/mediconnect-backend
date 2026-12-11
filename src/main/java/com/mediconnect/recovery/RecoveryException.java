package com.mediconnect.recovery;

/**
 * Rejection of a recovery operation or inbound event. Carries a stable machine-readable code; the message never
 * contains PHI. Codes: FORBIDDEN_ROLE, FORBIDDEN_CLINIC, INVALID_REQUEST, APPOINTMENT_NOT_FOUND, RECOVERY_NOT_FOUND,
 * EVENT_ID_CONFLICT, REBOOK_PATIENT_MISMATCH, ATTENDANCE_PATIENT_MISMATCH, and the other rejection codes in
 * {@link RecoveryTrackingServiceImpl}.
 */
public class RecoveryException extends RuntimeException {

    private final String code;

    public RecoveryException(String code) {
        super(code);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
