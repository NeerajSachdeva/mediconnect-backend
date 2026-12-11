package com.mediconnect.appointments;

import com.mediconnect.recovery.RecoveryStatus;
import java.time.Instant;
import java.util.UUID;

/** Minimal read projection for analytics keyset pages: identifiers and states only, no patient or provider data. */
public interface NoShowAnalyticsRow {

    UUID getId();

    Instant getNoShowTimestamp();

    AppointmentStatus getStatus();

    RecoveryStatus getRecoveryStatus();
}
