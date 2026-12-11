package com.mediconnect.audit;

/**
 * Port for recording clinical audit events (SPEC.md section 11). Fail-closed: implementations must throw if the event
 * cannot be durably recorded, so the protected operation fails instead of being reported as successful.
 */
public interface AuditSink {

    /** Records the event in the caller's transaction; an audit failure rolls back the audited change. */
    void record(AuditEvent event);
}
