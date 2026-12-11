package com.mediconnect.audit;

import java.util.UUID;
import org.springframework.data.repository.Repository;

/** Write-only on purpose: audit reads need a separate, access-controlled path that is not specified yet. */
public interface AuditEventRepository extends Repository<AuditEvent, UUID> {

    AuditEvent save(AuditEvent event);
}
