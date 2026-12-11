package com.mediconnect.security;

import com.mediconnect.patients.PatientContext;
import com.mediconnect.recovery.ScanContext;
import java.util.Set;
import java.util.UUID;

/**
 * Authenticated identity built ONLY from validated JWT claims. {@code clinicId} is the sole source of clinic scope;
 * request parameters are never trusted for it. For PATIENT and CLINICIAN the subject is the patient/provider UUID
 * (an assumption until a user/patient module defines the identity link, see SPEC.md open question 9).
 */
public record Caller(String subject, Role role, UUID clinicId, Set<String> scopes) {

    public boolean hasScope(String scope) {
        return scopes.contains(scope);
    }

    public ScanContext toContext(UUID correlationId) {
        return new ScanContext(clinicId, subject, role.name(), correlationId);
    }

    public PatientContext toPatientContext(UUID correlationId) {
        return new PatientContext(clinicId, subject, role.name(), correlationId);
    }
}
