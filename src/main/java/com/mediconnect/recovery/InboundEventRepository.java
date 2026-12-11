package com.mediconnect.recovery;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Clinic-scoped access to the inbound event ledger. */
public interface InboundEventRepository extends Repository<InboundEvent, UUID> {

    InboundEvent save(InboundEvent event);

    Optional<InboundEvent> findByEventIdAndClinicId(UUID eventId, UUID clinicId);

    /** Locking, so concurrent deliveries of the same event serialize on the ledger row. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from InboundEvent e where e.eventId = :eventId and e.clinicId = :clinicId")
    Optional<InboundEvent> findByEventIdAndClinicIdForUpdate(@Param("eventId") UUID eventId,
            @Param("clinicId") UUID clinicId);

    /** Parked events due for another attempt, ordered by {@code (next_attempt_at, event_id)}. Aligned with idx_inbound_parked. */
    @Query("""
            select e from InboundEvent e
            where e.clinicId = :clinicId
              and e.status = com.mediconnect.recovery.InboundEventStatus.PARKED
              and e.nextAttemptAt <= :now
            order by e.nextAttemptAt asc, e.eventId asc
            """)
    List<InboundEvent> findDueParked(@Param("clinicId") UUID clinicId, @Param("now") Instant now, Limit limit);
}
