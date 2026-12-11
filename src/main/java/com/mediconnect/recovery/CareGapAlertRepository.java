package com.mediconnect.recovery;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

/** Clinic-scoped access to care-gap alerts. */
public interface CareGapAlertRepository extends Repository<CareGapAlert, UUID> {

    CareGapAlert save(CareGapAlert alert);

    Optional<CareGapAlert> findByClinicIdAndTriggerAppointmentIdAndAlertType(UUID clinicId,
            UUID triggerAppointmentId, CareGapAlertType alertType);

    List<CareGapAlert> findByClinicIdAndPatientIdAndStatusIn(UUID clinicId, UUID patientId,
            Collection<CareGapStatus> statuses);
}
