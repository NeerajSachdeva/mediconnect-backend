package com.mediconnect.patients;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

/**
 * Clinic-scoped, soft-delete-aware access. There is deliberately no unscoped {@code findById}: every lookup carries the
 * clinic from the validated token and excludes deleted rows.
 */
public interface PatientRepository extends Repository<Patient, UUID> {

    Patient saveAndFlush(Patient patient);

    Optional<Patient> findByIdAndClinicIdAndDeletedAtIsNull(UUID id, UUID clinicId);
}
