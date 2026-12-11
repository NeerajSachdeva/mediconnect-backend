-- Inbound booking/attendance events (SPEC.md 10.4): dedupe by event id and bounded parking for out-of-order delivery.
-- Contains opaque ids and timestamps only; no PHI beyond identifiers.
CREATE TABLE inbound_event (
    event_id                uuid         NOT NULL,
    event_type              varchar(20)  NOT NULL,
    clinic_id               uuid         NOT NULL,
    patient_id              uuid         NOT NULL,
    appointment_id          uuid         NOT NULL,
    original_appointment_id uuid,
    occurred_at             timestamptz  NOT NULL,
    confirmed               boolean      NOT NULL,
    status                  varchar(20)  NOT NULL,
    attempt_count           integer      NOT NULL DEFAULT 0,
    next_attempt_at         timestamptz,
    received_at             timestamptz  NOT NULL,
    version                 bigint       NOT NULL DEFAULT 0,
    CONSTRAINT pk_inbound_event PRIMARY KEY (event_id),
    CONSTRAINT ck_inbound_type CHECK (event_type IN ('BOOKING', 'ATTENDANCE')),
    CONSTRAINT ck_inbound_status CHECK (status IN ('PROCESSED', 'PARKED', 'REJECTED', 'ABANDONED')),
    CONSTRAINT ck_inbound_attempts CHECK (attempt_count >= 0)
);

-- Parked-event retry poll, clinic scoped.
CREATE INDEX idx_inbound_parked ON inbound_event (clinic_id, status, next_attempt_at, event_id);

-- Opaque reference to the held priority slot so it can be released if the recovery expires (SPEC.md 11).
ALTER TABLE recovery_outreach ADD COLUMN priority_slot_ref varchar(100);

-- Find the recovery that a rebooked appointment is linked to (attendance handling).
CREATE INDEX idx_recovery_rebooked ON recovery_record (clinic_id, rebooked_appointment_id);
