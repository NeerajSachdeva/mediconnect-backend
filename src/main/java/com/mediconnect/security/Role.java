package com.mediconnect.security;

/** Roles accepted in the {@code role} claim (SPEC.md section 2). SYSTEM is internal and never an HTTP role. */
public enum Role {
    ADMIN,
    SCHEDULER,
    CLINICIAN,
    PATIENT
}
