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
import org.hibernate.annotations.CreationTimestamp;

/**
 * One outreach attempt. Stores only an approved template reference and an opaque vendor reference, never the message
 * body, phone number or push token. The idempotency key is globally unique so retries cannot create duplicates.
 */
@Entity
@Table(name = "recovery_outreach",
        uniqueConstraints = @UniqueConstraint(name = "uq_outreach_idem", columnNames = "idempotency_key"))
public class RecoveryOutreach {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "recovery_record_id", nullable = false, updatable = false)
    private UUID recoveryRecordId;

    @Column(name = "clinic_id", nullable = false, updatable = false)
    private UUID clinicId;

    @Column(name = "patient_id", nullable = false, updatable = false)
    private UUID patientId;

    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, length = 10, updatable = false)
    private OutreachChannel channel;

    @Column(name = "template_id", nullable = false, length = 50, updatable = false)
    private String templateId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private OutreachStatus status;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "provider_message_ref", length = 100)
    private String providerMessageRef;

    @Column(name = "failure_code", length = 50)
    private String failureCode;

    @Column(name = "priority_slot_ref", length = 100)
    private String prioritySlotRef;

    @Column(name = "idempotency_key", nullable = false, length = 100, updatable = false)
    private String idempotencyKey;

    @Column(name = "created_at", nullable = false, updatable = false)
    @CreationTimestamp
    private Instant createdAt;

    @Column(name = "sent_at")
    private Instant sentAt;

    @Version
    @Column(name = "version", nullable = false)
    private Long version;

    protected RecoveryOutreach() {
    }

    public RecoveryOutreach(UUID recoveryRecordId, UUID clinicId, UUID patientId, OutreachChannel channel,
            String templateId, String idempotencyKey) {
        this.recoveryRecordId = recoveryRecordId;
        this.clinicId = clinicId;
        this.patientId = patientId;
        this.channel = channel;
        this.templateId = templateId;
        this.idempotencyKey = idempotencyKey;
        this.status = OutreachStatus.QUEUED;
    }

    public UUID getId() { return id; }
    public UUID getRecoveryRecordId() { return recoveryRecordId; }
    public UUID getClinicId() { return clinicId; }
    public UUID getPatientId() { return patientId; }
    public OutreachChannel getChannel() { return channel; }
    public String getTemplateId() { return templateId; }
    public OutreachStatus getStatus() { return status; }
    public int getAttemptCount() { return attemptCount; }
    public String getProviderMessageRef() { return providerMessageRef; }
    public String getFailureCode() { return failureCode; }
    public String getPrioritySlotRef() { return prioritySlotRef; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getSentAt() { return sentAt; }
    public Long getVersion() { return version; }

    public void setStatus(OutreachStatus status) { this.status = status; }
    public void setAttemptCount(int attemptCount) { this.attemptCount = attemptCount; }
    public void setProviderMessageRef(String providerMessageRef) { this.providerMessageRef = providerMessageRef; }
    public void setFailureCode(String failureCode) { this.failureCode = failureCode; }
    public void setPrioritySlotRef(String prioritySlotRef) { this.prioritySlotRef = prioritySlotRef; }
    public void setSentAt(Instant sentAt) { this.sentAt = sentAt; }
}
