package com.mediconnect.recovery;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * Durable restart cursor and single-runner lease for a clinic scan. Contains no PHI. The cursor is
 * {@code (lastEndTime, lastAppointmentId)}; it must only be advanced in the same transaction as the batch effects.
 */
@Entity
@Table(name = "scan_checkpoint",
        uniqueConstraints = @UniqueConstraint(name = "uq_scan_checkpoint", columnNames = {"clinic_id", "scan_name"}))
public class ScanCheckpoint {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "clinic_id", nullable = false, updatable = false)
    private UUID clinicId;

    @Column(name = "scan_name", nullable = false, length = 50, updatable = false)
    private String scanName;

    @Column(name = "last_end_time")
    private Instant lastEndTime;

    @Column(name = "last_appointment_id")
    private UUID lastAppointmentId;

    @Column(name = "scan_run_id", nullable = false)
    private UUID scanRunId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ScanStatus status;

    @Column(name = "lease_owner", length = 100)
    private String leaseOwner;

    @Column(name = "lease_expires_at")
    private Instant leaseExpiresAt;

    @Column(name = "processed_count", nullable = false)
    private long processedCount;

    @Column(name = "failed_count", nullable = false)
    private long failedCount;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected ScanCheckpoint() {
    }

    public ScanCheckpoint(UUID clinicId, String scanName, UUID scanRunId) {
        this.clinicId = clinicId;
        this.scanName = scanName;
        this.scanRunId = scanRunId;
        this.status = ScanStatus.COMPLETED;
    }

    public UUID getId() { return id; }
    public UUID getClinicId() { return clinicId; }
    public String getScanName() { return scanName; }
    public Instant getLastEndTime() { return lastEndTime; }
    public UUID getLastAppointmentId() { return lastAppointmentId; }
    public UUID getScanRunId() { return scanRunId; }
    public ScanStatus getStatus() { return status; }
    public String getLeaseOwner() { return leaseOwner; }
    public Instant getLeaseExpiresAt() { return leaseExpiresAt; }
    public long getProcessedCount() { return processedCount; }
    public long getFailedCount() { return failedCount; }
    public Long getVersion() { return version; }
    public Instant getUpdatedAt() { return updatedAt; }
}
