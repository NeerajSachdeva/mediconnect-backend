package com.mediconnect.recovery;

/** Booking, attendance and expiry handling for missed-appointment recovery (SPEC.md 5.8 - 5.10). */
public interface RecoveryTrackingService {

    /**
     * Links a booking to the patient's open no-show. Requires role SYSTEM for the event's clinic, the SAME patient on
     * the booked and missed appointments, and {@code occurredAt} inside {@code [scheduledEnd, windowEnd]}. A booking
     * is never success. Duplicate events return DUPLICATE; unknown references are parked; invalid ones are recorded as
     * REJECTED and raised as {@link RecoveryException}.
     */
    EventOutcome processAppointmentBooking(ScanContext context, BookingEvent event);

    /**
     * Records confirmed attendance. The original no-show becomes RECOVERED only when the attended appointment is the
     * linked rebooking, belongs to the same patient and attendance happened on or before the recovery window end.
     */
    EventOutcome processAppointmentAttendance(ScanContext context, AttendanceEvent event);

    /** Re-processes up to {@code batchSize} parked events that are due. Returns how many were attempted. */
    int retryParkedEvents(ScanContext context, int batchSize);

    /** Expires recoveries whose window ended strictly before now, in independent batches with a keyset cursor. */
    ExpiryResult expireRecoveries(ScanContext context, int batchSize);
}
