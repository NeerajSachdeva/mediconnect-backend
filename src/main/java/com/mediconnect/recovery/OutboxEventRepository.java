package com.mediconnect.recovery;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Outbox access for the internal dispatcher. The outbox table has no clinic column in SPEC.md section 5.8, so these
 * queries are system-level and must never be reachable from a controller.
 */
public interface OutboxEventRepository extends Repository<OutboxEvent, UUID> {

    OutboxEvent save(OutboxEvent event);

    boolean existsByIdempotencyKey(String idempotencyKey);

    java.util.Optional<OutboxEvent> findById(UUID id);

    /**
     * Locking. Pending events due for delivery, ordered by {@code (next_attempt_at, id)}. Aligned with
     * {@code idx_outbox_pending} (status, next_attempt_at, id). The dispatcher moves claimed rows out of the due
     * set (status or next_attempt_at), so each poll starts from the head without an offset.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("""
            select e from OutboxEvent e
            where e.status = com.mediconnect.recovery.OutboxStatus.PENDING
              and e.nextAttemptAt <= :now
            order by e.nextAttemptAt asc, e.id asc
            """)
    List<OutboxEvent> findDuePending(@Param("now") Instant now, Limit limit);
}
