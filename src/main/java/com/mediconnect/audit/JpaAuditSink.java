package com.mediconnect.audit;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persists audit events inside the caller's transaction. MANDATORY propagation guarantees the audit row commits or
 * rolls back atomically with the change it describes and can never be written on its own by accident.
 */
@Component
public class JpaAuditSink implements AuditSink {

    private final AuditEventRepository repository;

    public JpaAuditSink(AuditEventRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(AuditEvent event) {
        repository.save(event);
    }
}
