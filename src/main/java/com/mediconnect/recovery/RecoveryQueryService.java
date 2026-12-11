package com.mediconnect.recovery;

import java.util.UUID;

/** Resource-protected read of an appointment's recovery state (SPEC.md 7 getAppointmentRecoveryStatus). */
public interface RecoveryQueryService {

    /**
     * Returns the status only if the caller owns the appointment (role PATIENT, subject = the appointment's patient) or
     * is its assigned clinician (role CLINICIAN, subject = the appointment's provider), always inside the token's
     * clinic. The authorization is part of the database lookup: {@code (id, clinic_id, patient_id|provider_id)}. Success
     * and denial are both audited; a failed audit write fails the call.
     *
     * @throws RecoveryException ACCESS_DENIED for any non-owner, other role, other clinic or unknown appointment; the
     *         cases are deliberately indistinguishable so that existence is not revealed
     */
    RecoveryStatusView getAppointmentRecoveryStatus(ScanContext context, UUID appointmentId);
}
