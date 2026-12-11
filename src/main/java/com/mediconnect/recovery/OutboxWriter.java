package com.mediconnect.recovery;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Writes transactional outbox rows in the caller's transaction, deduplicated by idempotency key. */
@Component
class OutboxWriter {

    static final String SLOT_RELEASE = "PRIORITY_SLOT_RELEASE_REQUESTED";
    static final String OUTREACH_SENT = "RECOVERY_OUTREACH_SENT";

    private final OutboxEventRepository outbox;
    private final RecoveryOutreachRepository outreaches;

    OutboxWriter(OutboxEventRepository outbox, RecoveryOutreachRepository outreaches) {
        this.outbox = outbox;
        this.outreaches = outreaches;
    }

    void enqueue(String eventType, String aggregateType, UUID aggregateId, String key, Map<String, Object> payload,
            Instant now) {
        if (!outbox.existsByIdempotencyKey(key)) {
            outbox.save(new OutboxEvent(aggregateType, aggregateId, eventType, payload, key, now));
        }
    }

    /** Requests release of a held priority slot, if one was ever reserved for the recovery. */
    void enqueueSlotReleaseIfHeld(RecoveryRecord record, Instant now) {
        List<RecoveryOutreach> rows = outreaches
                .findByRecoveryRecordIdAndClinicIdOrderByCreatedAtAscIdAsc(record.getId(), record.getClinicId());
        rows.stream().map(RecoveryOutreach::getPrioritySlotRef).filter(ref -> ref != null).findFirst()
                .ifPresent(ref -> enqueue(SLOT_RELEASE, "RecoveryRecord", record.getId(),
                        SLOT_RELEASE + ":" + record.getId(),
                        Map.of("clinicId", record.getClinicId().toString(), "slotRef", ref), now));
    }
}
