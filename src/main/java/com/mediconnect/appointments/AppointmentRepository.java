package com.mediconnect.appointments;

import jakarta.persistence.LockModeType;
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
import jakarta.persistence.QueryHint;

/**
 * Clinic-scoped access to appointments. Deliberately extends {@link Repository} (not JpaRepository) so there is no
 * unscoped {@code findById}/{@code findAll}; every read takes the clinic id taken from the validated token.
 *
 * <p>All list queries use keyset pagination with a unique tie-breaker ({@code id}) and a {@link Limit}; none use
 * offsets or page numbers. Methods marked "locking" must run inside a transaction and use
 * {@code FOR UPDATE SKIP LOCKED}.
 */
public interface AppointmentRepository extends Repository<Appointment, UUID> {

    String SKIP_LOCKED = "-2";

    Appointment save(Appointment appointment);

    Optional<Appointment> findByIdAndClinicId(UUID id, UUID clinicId);

    /** Clinician-patient relationship used to authorize patient reads: any appointment of this provider and patient. */
    boolean existsByClinicIdAndPatientIdAndProviderId(UUID clinicId, UUID patientId, UUID providerId);

    boolean existsByRebookedAppointmentIdAndClinicId(UUID rebookedAppointmentId, UUID clinicId);

    Optional<Appointment> findByIdAndClinicIdAndPatientId(UUID id, UUID clinicId, UUID patientId);

    Optional<Appointment> findByIdAndClinicIdAndProviderId(UUID id, UUID clinicId, UUID providerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Appointment a where a.id = :id and a.clinicId = :clinicId")
    Optional<Appointment> findByIdAndClinicIdForUpdate(@Param("id") UUID id, @Param("clinicId") UUID clinicId);

    /**
     * Locking. First eligible batch for the no-show scan. Aligned with {@code idx_appt_scan_eligible}
     * (clinic_id, status, scheduled_end_time, id): equality on clinic and status, range on end time, ordered by the
     * remaining index columns.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = SKIP_LOCKED))
    @Query("""
            select a from Appointment a
            where a.clinicId = :clinicId
              and a.status = com.mediconnect.appointments.AppointmentStatus.SCHEDULED
              and a.scheduledEndTime <= :cutoff
            order by a.scheduledEndTime asc, a.id asc
            """)
    List<Appointment> findEligibleNoShowBatch(@Param("clinicId") UUID clinicId, @Param("cutoff") Instant cutoff,
            Limit limit);

    /** Locking. Next eligible batch strictly after the cursor {@code (lastEndTime, lastId)}. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = SKIP_LOCKED))
    @Query("""
            select a from Appointment a
            where a.clinicId = :clinicId
              and a.status = com.mediconnect.appointments.AppointmentStatus.SCHEDULED
              and a.scheduledEndTime <= :cutoff
              and (a.scheduledEndTime > :lastEndTime
                   or (a.scheduledEndTime = :lastEndTime and a.id > :lastId))
            order by a.scheduledEndTime asc, a.id asc
            """)
    List<Appointment> findEligibleNoShowBatchAfter(@Param("clinicId") UUID clinicId,
            @Param("cutoff") Instant cutoff, @Param("lastEndTime") Instant lastEndTime,
            @Param("lastId") UUID lastId, Limit limit);

    /**
     * Locking. Catch-up pass (SPEC.md 9.2): eligible rows whose end time is behind the stored cursor, e.g. rows
     * rescheduled earlier or skipped while locked by another worker. Rows with an attendance or cancellation marker
     * are excluded: the scan never marks them, so returning them would make the catch-up pass repeat forever.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = SKIP_LOCKED))
    @Query("""
            select a from Appointment a
            where a.clinicId = :clinicId
              and a.status = com.mediconnect.appointments.AppointmentStatus.SCHEDULED
              and a.scheduledEndTime <= :cutoff
              and a.scheduledEndTime < :cursorEndTime
              and a.attendedAt is null
              and a.cancelledAt is null
            order by a.scheduledEndTime asc, a.id asc
            """)
    List<Appointment> findEligibleNoShowBatchBehindCursor(@Param("clinicId") UUID clinicId,
            @Param("cutoff") Instant cutoff, @Param("cursorEndTime") Instant cursorEndTime, Limit limit);

    /**
     * Locking, non-blocking. Returns empty when the row is absent OR currently locked by another transaction. Used by
     * expiry so it never waits for a lock that an event handler may hold while waiting for the recovery row.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = SKIP_LOCKED))
    @Query("select a from Appointment a where a.id = :id and a.clinicId = :clinicId")
    Optional<Appointment> findByIdAndClinicIdSkipLocked(@Param("id") UUID id, @Param("clinicId") UUID clinicId);

    /**
     * Count of the patient's appointments in the given statuses whose start time is within the inclusive window.
     * Aligned with {@code idx_appt_patient_history} (clinic_id, patient_id, status, scheduled_start_time). The caller
     * chooses the statuses because whether RECOVERED counts as a no-show is an open question (SPEC.md Q7).
     */
    @Query("""
            select count(a) from Appointment a
            where a.clinicId = :clinicId
              and a.patientId = :patientId
              and a.status in :statuses
              and a.scheduledStartTime >= :windowStart
              and a.scheduledStartTime <= :windowEnd
            """)
    long countByPatientInWindow(@Param("clinicId") UUID clinicId, @Param("patientId") UUID patientId,
            @Param("statuses") Collection<AppointmentStatus> statuses,
            @Param("windowStart") Instant windowStart, @Param("windowEnd") Instant windowEnd);

    /** First analytics page; {@code from} inclusive, {@code to} exclusive. Aligned with {@code idx_noshow_analytics}. */
    @Query("""
            select a.id as id, a.noShowTimestamp as noShowTimestamp, a.status as status,
                   a.recoveryStatus as recoveryStatus
            from Appointment a
            where a.clinicId = :clinicId
              and a.noShowTimestamp >= :from
              and a.noShowTimestamp < :to
            order by a.noShowTimestamp asc, a.id asc
            """)
    List<NoShowAnalyticsRow> findNoShowAnalyticsPage(@Param("clinicId") UUID clinicId,
            @Param("from") Instant from, @Param("to") Instant to, Limit limit);

    /** Next analytics page strictly after the cursor {@code (lastTimestamp, lastId)}. */
    @Query("""
            select a.id as id, a.noShowTimestamp as noShowTimestamp, a.status as status,
                   a.recoveryStatus as recoveryStatus
            from Appointment a
            where a.clinicId = :clinicId
              and a.noShowTimestamp >= :from
              and a.noShowTimestamp < :to
              and (a.noShowTimestamp > :lastTimestamp
                   or (a.noShowTimestamp = :lastTimestamp and a.id > :lastId))
            order by a.noShowTimestamp asc, a.id asc
            """)
    List<NoShowAnalyticsRow> findNoShowAnalyticsPageAfter(@Param("clinicId") UUID clinicId,
            @Param("from") Instant from, @Param("to") Instant to, @Param("lastTimestamp") Instant lastTimestamp,
            @Param("lastId") UUID lastId, Limit limit);

    /**
     * Daily no-show funnel for one clinic, bucketed by UTC day, ascending by day, at most {@code limit} buckets. Keyset
     * paging is done by the caller moving {@code from} past the last returned day, so no offset and no extra predicate
     * is needed and the range scan follows {@code idx_noshow_analytics} (clinic_id, no_show_timestamp, id). Counts only:
     * no patient, provider or appointment identifier leaves the database. Parameters are bound, never concatenated.
     */
    @Query(value = """
            select to_char(cast(timezone('UTC', a.no_show_timestamp) as date), 'YYYY-MM-DD') as "day",
                   count(*) as "noShows",
                   count(a.recovery_outreach_timestamp) as "outreached",
                   count(a.rebooked_appointment_id) as "rebooked",
                   count(*) filter (where a.status = 'RECOVERED') as "recovered",
                   count(*) filter (where a.recovery_status = 'EXPIRED') as "expired"
            from appointment a
            where a.clinic_id = :clinicId
              and a.no_show_timestamp >= :from
              and a.no_show_timestamp < :to
            group by 1
            order by 1 asc
            limit :limit
            """, nativeQuery = true)
    List<DailyNoShowStats> findDailyNoShowStats(@Param("clinicId") UUID clinicId, @Param("from") Instant from,
            @Param("to") Instant to, @Param("limit") int limit);
}
