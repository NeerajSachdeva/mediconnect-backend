-- Scan checkpoint and transactional outbox (SPEC.md 5.7-5.8). Neither table stores PHI.
CREATE TABLE scan_checkpoint (
    id                  uuid         NOT NULL,
    clinic_id           uuid         NOT NULL,
    scan_name           varchar(50)  NOT NULL,
    last_end_time       timestamptz,
    last_appointment_id uuid,
    scan_run_id         uuid         NOT NULL,
    status              varchar(20)  NOT NULL,
    lease_owner         varchar(100),
    lease_expires_at    timestamptz,
    processed_count     bigint       NOT NULL DEFAULT 0,
    failed_count        bigint       NOT NULL DEFAULT 0,
    version             bigint       NOT NULL DEFAULT 0,
    updated_at          timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT pk_scan_checkpoint PRIMARY KEY (id),
    CONSTRAINT uq_scan_checkpoint UNIQUE (clinic_id, scan_name),
    CONSTRAINT ck_scan_status CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED')),
    CONSTRAINT ck_scan_cursor_pair CHECK ((last_end_time IS NULL) = (last_appointment_id IS NULL)),
    CONSTRAINT ck_scan_counts CHECK (processed_count >= 0 AND failed_count >= 0)
);

CREATE TABLE outbox_event (
    id              uuid         NOT NULL,
    aggregate_type  varchar(50)  NOT NULL,
    aggregate_id    uuid         NOT NULL,
    event_type      varchar(50)  NOT NULL,
    payload         jsonb        NOT NULL,
    idempotency_key varchar(100) NOT NULL,
    status          varchar(20)  NOT NULL,
    attempt_count   integer      NOT NULL DEFAULT 0,
    next_attempt_at timestamptz  NOT NULL,
    created_at      timestamptz  NOT NULL DEFAULT now(),
    published_at    timestamptz,
    version         bigint       NOT NULL DEFAULT 0,
    CONSTRAINT pk_outbox_event PRIMARY KEY (id),
    CONSTRAINT uq_outbox_idem UNIQUE (idempotency_key),
    CONSTRAINT ck_outbox_status CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED')),
    CONSTRAINT ck_outbox_attempts CHECK (attempt_count >= 0)
);
