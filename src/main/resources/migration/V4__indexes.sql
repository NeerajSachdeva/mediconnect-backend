-- Non-unique indexes (SPEC.md section 6). Names, columns and column order must match the JPA @Index declarations.
-- Unique indexes (uq_appt_rebooked, uq_recovery_appointment, uq_outreach_idem, uq_care_gap_trigger,
-- uq_scan_checkpoint, uq_outbox_idem) are created as constraints in V1-V3.

-- Index 1: eligible no-show scan keyset (clinic equality, status equality, end-time range, id tie-breaker).
CREATE INDEX idx_appt_scan_eligible ON appointment (clinic_id, status, scheduled_end_time, id);

-- Index 2: 90-day patient history (clinic, patient, status equality, start-time range).
CREATE INDEX idx_appt_patient_history ON appointment (clinic_id, patient_id, status, scheduled_start_time);

-- Index 10: analytics keyset. SPEC.md declares it partial (WHERE no_show_timestamp IS NOT NULL); JPA @Index cannot
-- express a predicate, so it is created non-partial to keep ORM metadata and migration identical.
CREATE INDEX idx_noshow_analytics ON appointment (clinic_id, no_show_timestamp, id);

-- Index 5: expiry scan keyset.
CREATE INDEX idx_recovery_expiry ON recovery_record (clinic_id, status, window_end, id);

-- Index 7: outbox dispatcher poll.
CREATE INDEX idx_outbox_pending ON outbox_event (status, next_attempt_at, id);

-- Additional proposed index: open care-gap alerts per patient.
CREATE INDEX idx_care_gap_patient ON care_gap_alert (clinic_id, patient_id, status);
