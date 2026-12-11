package com.mediconnect.recovery;

/** Result of handling an inbound event. Rejections are thrown as {@link RecoveryException} after being recorded. */
public enum EventOutcome {
    /** Booking linked to the missed appointment; recovery is REBOOKED, not yet successful. */
    LINKED,
    ALREADY_LINKED,
    /** Same event id already handled. */
    DUPLICATE,
    /** Referenced data not visible yet; retried a bounded number of times. */
    PARKED,
    /** Parking attempts exhausted. */
    ABANDONED,
    ATTENDANCE_RECORDED,
    /** Confirmed attendance inside the window on a linked rebooking: the original is RECOVERED. */
    RECOVERED,
    /** Attendance on a linked rebooking arrived after the window: the recovery is EXPIRED. */
    RECOVERY_EXPIRED_LATE,
    /** Valid event with no effect on recovery. */
    IGNORED
}
