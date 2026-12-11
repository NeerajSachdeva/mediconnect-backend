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

/** Chronic no-show alert for a care coordinator. Unique per (trigger appointment, alert type). PHI-linking. */
@Entity
@Table(name = "care_gap_alert",
        uniqueConstraints = @UniqueConstraint(name = "uq_care_gap_trigger",
                columnNames = {"trigger_appointment_id", "alert_type"}),
        indexes = @Index(name = "idx_care_gap_patient", columnList = "clinic_id, patient_id, status"))
public class CareGapAlert {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "clinic_id", nullable = false, updatable = false)
    private UUID clinicId;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private UUID patientId;

    @Column(name = "trigger_appointment_id", nullable = false, updatable = false)
    private UUID triggerAppointmentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "alert_type", nullable = false, length = 30, updatable = false)
    private CareGapAlertType alertType;

    @Column(name = "no_show_count", nullable = false, updatable = false)
    private int noShowCount;

    @Column(name = "window_start", nullable = false, updatable = false)
    private Instant windowStart;

    @Column(name = "window_end", nullable = false, updatable = false)
    private Instant windowEnd;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private CareGapStatus status;

    @Column(name = "coordinator_ref", length = 100)
    private String coordinatorRef;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected CareGapAlert() {
    }

    public CareGapAlert(UUID clinicId, UUID patientId, UUID triggerAppointmentId, CareGapAlertType alertType,
            int noShowCount, Instant windowStart, Instant windowEnd) {
        this.clinicId = clinicId;
        this.patientId = patientId;
        this.triggerAppointmentId = triggerAppointmentId;
        this.alertType = alertType;
        this.noShowCount = noShowCount;
        this.windowStart = windowStart;
        this.windowEnd = windowEnd;
        this.status = CareGapStatus.OPEN;
    }

    public UUID getId() { return id; }
    public UUID getClinicId() { return clinicId; }
    public UUID getPatientId() { return patientId; }
    public UUID getTriggerAppointmentId() { return triggerAppointmentId; }
    public CareGapAlertType getAlertType() { return alertType; }
    public int getNoShowCount() { return noShowCount; }
    public Instant getWindowStart() { return windowStart; }
    public Instant getWindowEnd() { return windowEnd; }
    public CareGapStatus getStatus() { return status; }
    public String getCoordinatorRef() { return coordinatorRef; }
    public Long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }

    public void setStatus(CareGapStatus status) { this.status = status; }
    public void setCoordinatorRef(String coordinatorRef) { this.coordinatorRef = coordinatorRef; }
}
