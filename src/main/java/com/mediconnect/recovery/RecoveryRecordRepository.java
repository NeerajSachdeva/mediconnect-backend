package com.mediconnect.recovery;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Clinic-scoped access to recovery records. No unscoped ID lookups are exposed. */
public interface RecoveryRecordRepository extends Repository<RecoveryRecord, UUID> {

    String SKIP_LOCKED = "-2";

    RecoveryRecord save(RecoveryRecord record);

    Optional<RecoveryRecord> findByAppointmentIdAndClinicId(UUID appointmentId, UUID clinicId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from RecoveryRecord r where r.appointmentId = :appointmentId and r.clinicId = :clinicId")
    Optional<RecoveryRecord> findByAppointmentIdAndClinicIdForUpdate(@Param("appointmentId") UUID appointmentId,
            @Param("clinicId") UUID clinicId);

    /** Locking. The recovery that the given rebooked appointment is linked to, if any. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from RecoveryRecord r where r.rebookedAppointmentId = :rebookedId and r.clinicId = :clinicId")
    Optional<RecoveryRecord> findByRebookedAppointmentIdAndClinicIdForUpdate(@Param("rebookedId") UUID rebookedId,
            @Param("clinicId") UUID clinicId);

    /** Open recoveries of one patient whose window has not ended, oldest window first (for booking linkage). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select r from RecoveryRecord r
            where r.clinicId = :clinicId
              and r.patientId = :patientId
              and r.status in :openStatuses
              and r.windowEnd >= :asOf
            order by r.windowStart asc, r.id asc
            """)
    List<RecoveryRecord> findOpenByPatientForUpdate(@Param("clinicId") UUID clinicId,
            @Param("patientId") UUID patientId, @Param("openStatuses") Collection<RecoveryStatus> openStatuses,
            @Param("asOf") Instant asOf);

    /**
     * Locking. First batch of expired recoveries. Aligned with {@code idx_recovery_expiry}
     * (clinic_id, status, window_end, id).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = SKIP_LOCKED))
    @Query("""
            select r from RecoveryRecord r
            where r.clinicId = :clinicId
              and r.status in :openStatuses
              and r.windowEnd < :now
            order by r.windowEnd asc, r.id asc
            """)
    List<RecoveryRecord> findExpiredBatch(@Param("clinicId") UUID clinicId,
            @Param("openStatuses") Collection<RecoveryStatus> openStatuses, @Param("now") Instant now, Limit limit);

    /** Locking. Next expired batch strictly after the cursor {@code (lastWindowEnd, lastId)}. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = SKIP_LOCKED))
    @Query("""
            select r from RecoveryRecord r
            where r.clinicId = :clinicId
              and r.status in :openStatuses
              and r.windowEnd < :now
              and (r.windowEnd > :lastWindowEnd or (r.windowEnd = :lastWindowEnd and r.id > :lastId))
            order by r.windowEnd asc, r.id asc
            """)
    List<RecoveryRecord> findExpiredBatchAfter(@Param("clinicId") UUID clinicId,
            @Param("openStatuses") Collection<RecoveryStatus> openStatuses, @Param("now") Instant now,
            @Param("lastWindowEnd") Instant lastWindowEnd, @Param("lastId") UUID lastId, Limit limit);
}
