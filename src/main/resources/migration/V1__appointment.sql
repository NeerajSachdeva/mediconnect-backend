-- Appointment persistence (SPEC.md 5.2). All instants are UTC (timestamptz).
-- patient_id has no foreign key yet: the patient table is not part of this change (see unresolved problems).
CREATE TABLE appointment (
    id                          uuid         NOT NULL,
    patient_id                  uuid         NOT NULL,
    provider_id                 uuid         NOT NULL,
    clinic_id                   uuid         NOT NULL,
    scheduled_start_time        timestamptz  NOT NULL,
    scheduled_end_time          timestamptz  NOT NULL,
    appointment_type            varchar(20)  NOT NULL,
    status                      varchar(20)  NOT NULL,
    cancelled_at                timestamptz,
    attended_at                 timestamptz,
    no_show_timestamp           timestamptz,
    recovery_outreach_timestamp timestamptz,
    rebooked_appointment_id     uuid,
    recovery_status             varchar(20),
    version                     bigint       NOT NULL DEFAULT 0,
    created_at                  timestamptz  NOT NULL DEFAULT now(),
    updated_at                  timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT pk_appointment PRIMARY KEY (id),
    CONSTRAINT fk_appt_rebooked FOREIGN KEY (rebooked_appointment_id) REFERENCES appointment (id),
    CONSTRAINT uq_appt_rebooked UNIQUE (rebooked_appointment_id),
    CONSTRAINT ck_appt_time_order CHECK (scheduled_end_time > scheduled_start_time),
    CONSTRAINT ck_appt_type CHECK (appointment_type IN ('IN_PERSON', 'TELEHEALTH')),
    CONSTRAINT ck_appt_status CHECK (status IN ('SCHEDULED', 'ATTENDED', 'NO_SHOW', 'CANCELLED', 'RECOVERED')),
    CONSTRAINT ck_appt_recovery_status CHECK (
        recovery_status IS NULL
        OR recovery_status IN ('PENDING', 'OUTREACHED', 'REBOOKED', 'ATTENDED', 'EXPIRED')),
    CONSTRAINT ck_appt_noshow_ts CHECK (
        (status IN ('NO_SHOW', 'RECOVERED')) = (no_show_timestamp IS NOT NULL)),
    CONSTRAINT ck_appt_recovery_only_noshow CHECK (
        recovery_status IS NULL OR status IN ('NO_SHOW', 'RECOVERED')),
    CONSTRAINT ck_appt_rebook_not_self CHECK (
        rebooked_appointment_id IS NULL OR rebooked_appointment_id <> id)
);
