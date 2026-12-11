package com.mediconnect.patients;

/** Rejection with a stable machine-readable code (ACCESS_DENIED, PATIENT_NOT_FOUND, PATIENT_VERSION_CONFLICT). */
public class PatientException extends RuntimeException {

    private final String code;

    public PatientException(String code) {
        super(code);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
