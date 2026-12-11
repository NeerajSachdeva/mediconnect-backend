package com.mediconnect.appointments;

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
import com.mediconnect.recovery.RecoveryStatus;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * Persistence state of an appointment. Contains PHI-linking data (patient, provider, clinic, time); it is not an API
 * contract and must never be serialized to clients. All timestamps are UTC instants. Indexes must stay identical to
 * the Flyway migration {@code V4__indexes.sql} (SPEC.md section 6).
 */
@Entity
@Table(name = "appointment",
        uniqueConstraints = @UniqueConstraint(name = "uq_appt_rebooked", columnNames = "rebooked_appointment_id"),
        indexes = {
                @Index(name = "idx_appt_scan_eligible", columnList = "clinic_id, status, scheduled_end_time, id"),
                @Index(name = "idx_appt_patient_history",
                        columnList = "clinic_id, patient_id, status, scheduled_start_time"),
                @Index(name = "idx_noshow_analytics", columnList = "clinic_id, no_show_timestamp, id")
        })
public class Appointment {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private UUID patientId;

    @Column(name = "provider_id", nullable = false)
    private UUID providerId;

    @Column(name = "clinic_id", nullable = false, updatable = false)
    private UUID clinicId;

    @Column(name = "scheduled_start_time", nullable = false)
    private Instant scheduledStartTime;

    @Column(name = "scheduled_end_time", nullable = false)
    private Instant scheduledEndTime;

    @Enumerated(EnumType.STRING)
    @Column(name = "appointment_type", nullable = false, length = 20)
    private AppointmentType appointmentType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private AppointmentStatus status;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "attended_at")
    private Instant attendedAt;

    @Column(name = "no_show_timestamp")
    private Instant noShowTimestamp;

    @Column(name = "recovery_outreach_timestamp")
    private Instant recoveryOutreachTimestamp;

    @Column(name = "rebooked_appointment_id")
    private UUID rebookedAppointmentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "recovery_status", length = 20)
    private RecoveryStatus recoveryStatus;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Appointment() {
    }

    public Appointment(UUID patientId, UUID providerId, UUID clinicId, Instant scheduledStartTime,
            Instant scheduledEndTime, AppointmentType appointmentType) {
        this.patientId = patientId;
        this.providerId = providerId;
        this.clinicId = clinicId;
        this.scheduledStartTime = scheduledStartTime;
        this.scheduledEndTime = scheduledEndTime;
        this.appointmentType = appointmentType;
        this.status = AppointmentStatus.SCHEDULED;
    }

    public UUID getId() { return id; }
    public UUID getPatientId() { return patientId; }
    public UUID getProviderId() { return providerId; }
    public UUID getClinicId() { return clinicId; }
    public Instant getScheduledStartTime() { return scheduledStartTime; }
    public Instant getScheduledEndTime() { return scheduledEndTime; }
    public AppointmentType getAppointmentType() { return appointmentType; }
    public AppointmentStatus getStatus() { return status; }
    public Instant getCancelledAt() { return cancelledAt; }
    public Instant getAttendedAt() { return attendedAt; }
    public Instant getNoShowTimestamp() { return noShowTimestamp; }
    public Instant getRecoveryOutreachTimestamp() { return recoveryOutreachTimestamp; }
    public UUID getRebookedAppointmentId() { return rebookedAppointmentId; }
    public RecoveryStatus getRecoveryStatus() { return recoveryStatus; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    public void setProviderId(UUID providerId) { this.providerId = providerId; }
    public void setScheduledStartTime(Instant scheduledStartTime) { this.scheduledStartTime = scheduledStartTime; }
    public void setScheduledEndTime(Instant scheduledEndTime) { this.scheduledEndTime = scheduledEndTime; }
    public void setAppointmentType(AppointmentType appointmentType) { this.appointmentType = appointmentType; }
    public void setStatus(AppointmentStatus status) { this.status = status; }
    public void setCancelledAt(Instant cancelledAt) { this.cancelledAt = cancelledAt; }
    public void setAttendedAt(Instant attendedAt) { this.attendedAt = attendedAt; }
    public void setNoShowTimestamp(Instant noShowTimestamp) { this.noShowTimestamp = noShowTimestamp; }
    public void setRecoveryOutreachTimestamp(Instant recoveryOutreachTimestamp) {
        this.recoveryOutreachTimestamp = recoveryOutreachTimestamp;
    }
    public void setRebookedAppointmentId(UUID rebookedAppointmentId) {
        this.rebookedAppointmentId = rebookedAppointmentId;
    }
    public void setRecoveryStatus(RecoveryStatus recoveryStatus) { this.recoveryStatus = recoveryStatus; }
}
