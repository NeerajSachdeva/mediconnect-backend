-- Recovery, outreach and care-gap persistence (SPEC.md 5.3-5.5).
CREATE TABLE recovery_record (
    id                      uuid         NOT NULL,
    appointment_id          uuid         NOT NULL,
    clinic_id               uuid         NOT NULL,
    patient_id              uuid         NOT NULL,
    rebooked_appointment_id uuid,
    status                  varchar(20)  NOT NULL,
    window_start            timestamptz  NOT NULL,
    window_end              timestamptz  NOT NULL,
    outcome_at              timestamptz,
    version                 bigint       NOT NULL DEFAULT 0,
    created_at              timestamptz  NOT NULL DEFAULT now(),
    updated_at              timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT pk_recovery_record PRIMARY KEY (id),
    CONSTRAINT fk_recovery_appointment FOREIGN KEY (appointment_id) REFERENCES appointment (id),
    CONSTRAINT fk_recovery_rebooked FOREIGN KEY (rebooked_appointment_id) REFERENCES appointment (id),
    CONSTRAINT uq_recovery_appointment UNIQUE (appointment_id),
    CONSTRAINT ck_recovery_status CHECK (status IN ('PENDING', 'OUTREACHED', 'REBOOKED', 'ATTENDED', 'EXPIRED')),
    CONSTRAINT ck_recovery_window CHECK (window_end > window_start)
);

CREATE TABLE recovery_outreach (
    id                   uuid         NOT NULL,
    recovery_record_id   uuid         NOT NULL,
    clinic_id            uuid         NOT NULL,
    patient_id           uuid         NOT NULL,
    channel              varchar(10)  NOT NULL,
    template_id          varchar(50)  NOT NULL,
    status               varchar(20)  NOT NULL,
    attempt_count        integer      NOT NULL DEFAULT 0,
    provider_message_ref varchar(100),
    failure_code         varchar(50),
    idempotency_key      varchar(100) NOT NULL,
    created_at           timestamptz  NOT NULL DEFAULT now(),
    sent_at              timestamptz,
    version              bigint       NOT NULL DEFAULT 0,
    CONSTRAINT pk_recovery_outreach PRIMARY KEY (id),
    CONSTRAINT fk_outreach_recovery FOREIGN KEY (recovery_record_id) REFERENCES recovery_record (id),
    CONSTRAINT uq_outreach_idem UNIQUE (idempotency_key),
    CONSTRAINT ck_outreach_channel CHECK (channel IN ('SMS', 'PUSH')),
    CONSTRAINT ck_outreach_status CHECK (status IN ('QUEUED', 'SENT', 'FAILED', 'SKIPPED_NO_CONSENT')),
    CONSTRAINT ck_outreach_attempts CHECK (attempt_count >= 0)
);

-- no_show_count is only required to be positive: the chronic threshold (3) is configurable (SPEC.md open question 6).
CREATE TABLE care_gap_alert (
    id                     uuid         NOT NULL,
    clinic_id              uuid         NOT NULL,
    patient_id             uuid         NOT NULL,
    trigger_appointment_id uuid         NOT NULL,
    alert_type             varchar(30)  NOT NULL,
    no_show_count          integer      NOT NULL,
    window_start           timestamptz  NOT NULL,
    window_end             timestamptz  NOT NULL,
    status                 varchar(20)  NOT NULL,
    coordinator_ref        varchar(100),
    version                bigint       NOT NULL DEFAULT 0,
    created_at             timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT pk_care_gap_alert PRIMARY KEY (id),
    CONSTRAINT fk_care_gap_trigger FOREIGN KEY (trigger_appointment_id) REFERENCES appointment (id),
    CONSTRAINT uq_care_gap_trigger UNIQUE (trigger_appointment_id, alert_type),
    CONSTRAINT ck_care_gap_type CHECK (alert_type IN ('CHRONIC_NO_SHOW')),
    CONSTRAINT ck_care_gap_status CHECK (status IN ('OPEN', 'ACKNOWLEDGED', 'CLOSED', 'DELIVERY_FAILED')),
    CONSTRAINT ck_care_gap_count CHECK (no_show_count > 0),
    CONSTRAINT ck_care_gap_window CHECK (window_end > window_start)
);
