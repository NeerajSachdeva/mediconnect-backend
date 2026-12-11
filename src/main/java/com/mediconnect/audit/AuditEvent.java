package com.mediconnect.audit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/**
 * Clinical audit record (SPEC.md 5.6). Append-only and free of PHI: it holds the actor, an opaque resource reference,
 * the outcome and a non-identifying correlation id. It is distinct from operational logs.
 */
@Entity
@Immutable
@Table(name = "audit_event",
        indexes = @Index(name = "idx_audit_clinic_time", columnList = "clinic_id, occurred_at, id"))
public class AuditEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    @Column(name = "actor_id", nullable = false, length = 100, updatable = false)
    private String actorId;

    @Column(name = "actor_role", nullable = false, length = 30, updatable = false)
    private String actorRole;

    @Column(name = "clinic_id", nullable = false, updatable = false)
    private UUID clinicId;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, length = 50, updatable = false)
    private AuditAction action;

    @Column(name = "resource_type", nullable = false, length = 50, updatable = false)
    private String resourceType;

    @Column(name = "resource_id", nullable = false, updatable = false)
    private UUID resourceId;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome", nullable = false, length = 20, updatable = false)
    private AuditOutcome outcome;

    @Column(name = "correlation_id", nullable = false, updatable = false)
    private UUID correlationId;

    protected AuditEvent() {
    }

    public AuditEvent(Instant occurredAt, String actorId, String actorRole, UUID clinicId, AuditAction action,
            String resourceType, UUID resourceId, AuditOutcome outcome, UUID correlationId) {
        this.occurredAt = occurredAt;
        this.actorId = actorId;
        this.actorRole = actorRole;
        this.clinicId = clinicId;
        this.action = action;
        this.resourceType = resourceType;
        this.resourceId = resourceId;
        this.outcome = outcome;
        this.correlationId = correlationId;
    }

    public UUID getId() { return id; }
    public Instant getOccurredAt() { return occurredAt; }
    public String getActorId() { return actorId; }
    public String getActorRole() { return actorRole; }
    public UUID getClinicId() { return clinicId; }
    public AuditAction getAction() { return action; }
    public String getResourceType() { return resourceType; }
    public UUID getResourceId() { return resourceId; }
    public AuditOutcome getOutcome() { return outcome; }
    public UUID getCorrelationId() { return correlationId; }
}
