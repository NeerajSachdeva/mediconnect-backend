package com.mediconnect.recovery;

import com.mediconnect.audit.AuditAction;
import com.mediconnect.audit.AuditEvent;
import com.mediconnect.audit.AuditOutcome;
import com.mediconnect.audit.AuditSink;
import java.time.Clock;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Audit and authorization helper for the recovery services. {@link #record} joins the caller's transaction (fail
 * closed); denials are written in their own transaction because the denied operation never commits.
 */
@Component
class RecoveryAuditor {

    private static final Set<String> OPERATOR_ROLES = Set.of("ADMIN", "SCHEDULER", "SYSTEM");

    private final AuditSink sink;
    private final Clock clock;
    private final TransactionTemplate requiresNew;

    RecoveryAuditor(AuditSink sink, Clock clock, PlatformTransactionManager transactionManager) {
        this.sink = sink;
        this.clock = clock;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    void record(ScanContext ctx, AuditAction action, String resourceType, UUID resourceId, AuditOutcome outcome) {
        sink.record(new AuditEvent(clock.instant(), ctx.actorId(), ctx.actorRole(), ctx.clinicId(), action,
                resourceType, resourceId, outcome, ctx.correlationId()));
    }

    /** ADMIN, SCHEDULER or SYSTEM may drive recovery operations for their own clinic. */
    void requireOperator(ScanContext ctx) {
        if (!OPERATOR_ROLES.contains(ctx.actorRole())) {
            denied(ctx, ctx.clinicId());
            throw new RecoveryException("FORBIDDEN_ROLE");
        }
    }

    /** Inbound events come from the scheduling system only, and only for the clinic of the authenticated context. */
    void requireSystemFor(ScanContext ctx, UUID eventClinicId) {
        if (!"SYSTEM".equals(ctx.actorRole())) {
            denied(ctx, eventClinicId);
            throw new RecoveryException("FORBIDDEN_ROLE");
        }
        if (!ctx.clinicId().equals(eventClinicId)) {
            denied(ctx, eventClinicId);
            throw new RecoveryException("FORBIDDEN_CLINIC");
        }
    }

    private void denied(ScanContext ctx, UUID clinicId) {
        requiresNew.executeWithoutResult(status -> record(ctx, AuditAction.RECOVERY_ACCESS_DENIED, "CLINIC",
                clinicId, AuditOutcome.DENIED));
    }
}
