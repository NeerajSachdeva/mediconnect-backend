package com.mediconnect.recovery;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/**
 * Ledger of inbound booking/attendance events. The event id is the primary key, so a replayed event is detected by
 * the database itself. A PARKED row keeps everything needed to retry an out-of-order event a bounded number of
 * times. Identifiers and timestamps only.
 */
@Entity
@Table(name = "inbound_event",
        indexes = @Index(name = "idx_inbound_parked", columnList = "clinic_id, status, next_attempt_at, event_id"))
public class InboundEvent {

    @Id
    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 20, updatable = false)
    private InboundEventType eventType;

    @Column(name = "clinic_id", nullable = false, updatable = false)
    private UUID clinicId;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private UUID patientId;

    @Column(name = "appointment_id", nullable = false, updatable = false)
    private UUID appointmentId;

    @Column(name = "original_appointment_id", updatable = false)
    private UUID originalAppointmentId;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "confirmed", nullable = false, updatable = false)
    private boolean confirmed;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private InboundEventStatus status;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "received_at", nullable = false, updatable = false)
    private Instant receivedAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected InboundEvent() {
    }

    public InboundEvent(UUID eventId, InboundEventType eventType, UUID clinicId, UUID patientId, UUID appointmentId,
            UUID originalAppointmentId, Instant occurredAt, boolean confirmed, Instant receivedAt) {
        this.eventId = eventId;
        this.eventType = eventType;
        this.clinicId = clinicId;
        this.patientId = patientId;
        this.appointmentId = appointmentId;
        this.originalAppointmentId = originalAppointmentId;
        this.occurredAt = occurredAt;
        this.confirmed = confirmed;
        this.receivedAt = receivedAt;
        this.status = InboundEventStatus.PROCESSED;
    }

    public UUID getEventId() { return eventId; }
    public InboundEventType getEventType() { return eventType; }
    public UUID getClinicId() { return clinicId; }
    public UUID getPatientId() { return patientId; }
    public UUID getAppointmentId() { return appointmentId; }
    public UUID getOriginalAppointmentId() { return originalAppointmentId; }
    public Instant getOccurredAt() { return occurredAt; }
    public boolean isConfirmed() { return confirmed; }
    public InboundEventStatus getStatus() { return status; }
    public int getAttemptCount() { return attemptCount; }
    public Instant getNextAttemptAt() { return nextAttemptAt; }
    public Instant getReceivedAt() { return receivedAt; }
    public Long getVersion() { return version; }

    public void setStatus(InboundEventStatus status) { this.status = status; }
    public void setAttemptCount(int attemptCount) { this.attemptCount = attemptCount; }
    public void setNextAttemptAt(Instant nextAttemptAt) { this.nextAttemptAt = nextAttemptAt; }
}
