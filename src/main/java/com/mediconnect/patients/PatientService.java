package com.mediconnect.patients;

import java.util.UUID;

/**
 * Patient use cases. Authorization is enforced here, per resource, in addition to the route rules. Every call is
 * clinic-scoped by the context and audited (fail closed). Matrix:
 * <ul>
 * <li>create, update, delete: ADMIN of the clinic only;</li>
 * <li>get: ADMIN of the clinic; PATIENT only for their own id (subject == patient id, SPEC open question 9);
 *     CLINICIAN only with an existing appointment as provider for that patient in the clinic.</li>
 * </ul>
 */
public interface PatientService {

    PatientView create(PatientContext context, PatientData data);

    /**
     * @throws PatientException ACCESS_DENIED for a non-owner or unrelated clinician, another clinic, a deleted or
     *         unknown id (indistinguishable); PATIENT_NOT_FOUND only for an ADMIN of the same clinic
     */
    PatientView get(PatientContext context, UUID patientId);

    /** @throws PatientException PATIENT_VERSION_CONFLICT if {@code expectedVersion} is stale */
    PatientView update(PatientContext context, UUID patientId, PatientData data, long expectedVersion);

    /** Soft delete: sets {@code deletedAt}; the row and its audit trail are kept. */
    void delete(PatientContext context, UUID patientId);
}
