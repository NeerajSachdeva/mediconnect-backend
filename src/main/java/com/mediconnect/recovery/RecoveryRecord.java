package com.mediconnect.recovery;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/** One recovery attempt per no-show appointment (unique on appointment_id for idempotency). PHI-linking. */
@Entity
@Table(name = "recovery_record",
        uniqueConstraints = @UniqueConstraint(name = "uq_recovery_appointment", columnNames = "appointment_id"),
        indexes = {
                @Index(name = "idx_recovery_expiry", columnList = "clinic_id, status, window_end, id"),
                @Index(name = "idx_recovery_rebooked", columnList = "clinic_id, rebooked_appointment_id")
        })
public class RecoveryRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "appointment_id", nullable = false, updatable = false)
    private UUID appointmentId;

    @Column(name = "clinic_id", nullable = false, updatable = false)
    private UUID clinicId;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private UUID patientId;

    @Column(name = "rebooked_appointment_id")
    private UUID rebookedAppointmentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private RecoveryStatus status;

    @Column(name = "window_start", nullable = false, updatable = false)
    private Instant windowStart;

    @Column(name = "window_end", nullable = false, updatable = false)
    private Instant windowEnd;

    @Column(name = "outcome_at")
    private Instant outcomeAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected RecoveryRecord() {
    }

    public RecoveryRecord(UUID appointmentId, UUID clinicId, UUID patientId, Instant windowStart, Instant windowEnd) {
        this.appointmentId = appointmentId;
        this.clinicId = clinicId;
        this.patientId = patientId;
        this.windowStart = windowStart;
        this.windowEnd = windowEnd;
        this.status = RecoveryStatus.PENDING;
    }

    public UUID getId() { return id; }
    public UUID getAppointmentId() { return appointmentId; }
    public UUID getClinicId() { return clinicId; }
    public UUID getPatientId() { return patientId; }
    public UUID getRebookedAppointmentId() { return rebookedAppointmentId; }
    public RecoveryStatus getStatus() { return status; }
    public Instant getWindowStart() { return windowStart; }
    public Instant getWindowEnd() { return windowEnd; }
    public Instant getOutcomeAt() { return outcomeAt; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void setRebookedAppointmentId(UUID rebookedAppointmentId) {
        this.rebookedAppointmentId = rebookedAppointmentId;
    }
    public void setStatus(RecoveryStatus status) { this.status = status; }
    public void setOutcomeAt(Instant outcomeAt) { this.outcomeAt = outcomeAt; }
}
