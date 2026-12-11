package com.mediconnect.api;

import com.mediconnect.appointments.AppointmentStatus;
import com.mediconnect.recovery.RecoveryStatus;
import com.mediconnect.recovery.RecoveryStatusView;
import java.time.Instant;
import java.util.UUID;

/** Minimal-PHI response: no names, contact data, clinic, patient or provider identifiers, or clinical content. */
public record RecoveryStatusResponse(UUID appointmentId, AppointmentStatus status, RecoveryStatus recoveryStatus,
        Instant noShowTimestamp, Instant recoveryOutreachTimestamp, UUID rebookedAppointmentId,
        Instant recoveryWindowEnd) {

    static RecoveryStatusResponse from(RecoveryStatusView view) {
        return new RecoveryStatusResponse(view.appointmentId(), view.status(), view.recoveryStatus(),
                view.noShowTimestamp(), view.recoveryOutreachTimestamp(), view.rebookedAppointmentId(),
                view.recoveryWindowEnd());
    }
}
