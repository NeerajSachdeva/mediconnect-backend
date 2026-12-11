package com.mediconnect.appointments;

/** Lifecycle state of an appointment (SPEC.md section 5.2). */
public enum AppointmentStatus {
    SCHEDULED,
    ATTENDED,
    NO_SHOW,
    CANCELLED,
    RECOVERED
}
