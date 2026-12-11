package com.mediconnect.recovery;

import java.time.Instant;
import java.util.UUID;

/** Result of one committed batch. The cursor fields are the durable checkpoint written in the same transaction. */
public record BatchResult(int scanned, int marked, int skipped, int chronicAlerts, Instant lastEndTime,
        UUID lastAppointmentId, boolean hasMore) {
}
