package com.mediconnect.recovery;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Checkpoint and lease handling. The state-changing methods are single conditional UPDATE statements fenced by the
 * lease owner and run id, so a worker whose lease expired cannot advance or release another worker's checkpoint. All
 * of them must be called inside the batch transaction so the cursor commits atomically with the batch effects.
 * Each returns the number of rows updated; 0 means the caller no longer holds the lease.
 */
public interface ScanCheckpointRepository extends Repository<ScanCheckpoint, UUID> {

    ScanCheckpoint save(ScanCheckpoint checkpoint);

    Optional<ScanCheckpoint> findByClinicIdAndScanName(UUID clinicId, String scanName);

    /** Takes the lease if it is free, expired, or already held by the same owner. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update ScanCheckpoint c
               set c.leaseOwner = :owner, c.leaseExpiresAt = :leaseExpiresAt, c.scanRunId = :runId,
                   c.status = com.mediconnect.recovery.ScanStatus.RUNNING, c.version = c.version + 1
             where c.clinicId = :clinicId and c.scanName = :scanName
               and (c.leaseOwner is null or c.leaseExpiresAt < :now or c.leaseOwner = :owner)
            """)
    int tryAcquireLease(@Param("clinicId") UUID clinicId, @Param("scanName") String scanName,
            @Param("owner") String owner, @Param("runId") UUID runId, @Param("now") Instant now,
            @Param("leaseExpiresAt") Instant leaseExpiresAt);

    /** Advances the cursor and counters only for the current lease holder and run. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update ScanCheckpoint c
               set c.lastEndTime = :lastEndTime, c.lastAppointmentId = :lastAppointmentId,
                   c.processedCount = c.processedCount + :processed, c.failedCount = c.failedCount + :failed,
                   c.leaseExpiresAt = :leaseExpiresAt, c.version = c.version + 1
             where c.clinicId = :clinicId and c.scanName = :scanName
               and c.leaseOwner = :owner and c.scanRunId = :runId
            """)
    int advanceCursor(@Param("clinicId") UUID clinicId, @Param("scanName") String scanName,
            @Param("owner") String owner, @Param("runId") UUID runId,
            @Param("lastEndTime") Instant lastEndTime, @Param("lastAppointmentId") UUID lastAppointmentId,
            @Param("processed") long processed, @Param("failed") long failed,
            @Param("leaseExpiresAt") Instant leaseExpiresAt);

    /** Releases the lease with a final status; {@code resetCursor} is used after a full completed pass. */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update ScanCheckpoint c
               set c.status = :status, c.leaseOwner = null, c.leaseExpiresAt = null,
                   c.lastEndTime = case when :resetCursor = true then null else c.lastEndTime end,
                   c.lastAppointmentId = case when :resetCursor = true then null else c.lastAppointmentId end,
                   c.version = c.version + 1
             where c.clinicId = :clinicId and c.scanName = :scanName
               and c.leaseOwner = :owner and c.scanRunId = :runId
            """)
    int releaseLease(@Param("clinicId") UUID clinicId, @Param("scanName") String scanName,
            @Param("owner") String owner, @Param("runId") UUID runId, @Param("status") ScanStatus status,
            @Param("resetCursor") boolean resetCursor);
}
