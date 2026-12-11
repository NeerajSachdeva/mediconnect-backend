package com.mediconnect.recovery;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.repository.Repository;

/** Clinic-scoped access to outreach attempts. Duplicate idempotency keys are rejected by a unique constraint. */
public interface RecoveryOutreachRepository extends Repository<RecoveryOutreach, UUID> {

    RecoveryOutreach save(RecoveryOutreach outreach);

    Optional<RecoveryOutreach> findByClinicIdAndIdempotencyKey(UUID clinicId, String idempotencyKey);

    List<RecoveryOutreach> findByRecoveryRecordIdAndClinicIdOrderByCreatedAtAscIdAsc(UUID recoveryRecordId,
            UUID clinicId);
}
