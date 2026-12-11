package com.mediconnect.api;

import com.mediconnect.audit.AuditAction;
import com.mediconnect.audit.AuditEvent;
import com.mediconnect.audit.AuditOutcome;
import com.mediconnect.audit.AuditSink;
import com.mediconnect.security.Caller;
import java.time.Clock;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Audits denials raised by the security filter chain, which run outside any service transaction. */
@Component
public class ApiAuditor {

    private static final Logger log = LoggerFactory.getLogger(ApiAuditor.class);

    private final AuditSink sink;
    private final Clock clock;
    private final TransactionTemplate requiresNew;

    ApiAuditor(AuditSink sink, Clock clock, PlatformTransactionManager transactionManager) {
        this.sink = sink;
        this.clock = clock;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** The request is denied either way; if the audit write fails that is logged without PHI and the 403 stands. */
    public void recordDenied(Caller caller, String resourceType, UUID resourceId, UUID correlationId) {
        try {
            requiresNew.executeWithoutResult(status -> sink.record(new AuditEvent(clock.instant(),
                    caller.subject(), caller.role().name(), caller.clinicId(), AuditAction.API_ACCESS_DENIED,
                    resourceType, resourceId, AuditOutcome.DENIED, correlationId)));
        } catch (RuntimeException e) {
            log.error("Denial audit failed correlationId={} cause={}", correlationId, e.getClass().getSimpleName());
        }
    }
}
