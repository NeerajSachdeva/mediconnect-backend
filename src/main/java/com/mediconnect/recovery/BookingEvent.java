package com.mediconnect.recovery;

import java.time.Instant;
import java.util.UUID;

/**
 * A patient booked {@code bookedAppointmentId}. {@code originalAppointmentId} is an optional hint from the scheduling
 * system naming the missed appointment being rebooked; without it the oldest open recovery of the same patient is used.
 */
public record BookingEvent(UUID eventId, UUID clinicId, UUID patientId, UUID bookedAppointmentId,
        UUID originalAppointmentId, Instant occurredAt) {
}
