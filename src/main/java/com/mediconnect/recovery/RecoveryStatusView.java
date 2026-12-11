package com.mediconnect.recovery;

import com.mediconnect.appointments.AppointmentStatus;
import java.time.Instant;
import java.util.UUID;

/** Minimum recovery information for one appointment: states, timestamps and one linked appointment id. No PHI. */
public record RecoveryStatusView(UUID appointmentId, AppointmentStatus status, RecoveryStatus recoveryStatus,
        Instant noShowTimestamp, Instant recoveryOutreachTimestamp, UUID rebookedAppointmentId,
        Instant recoveryWindowEnd) {
}
