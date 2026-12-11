-- Patient demographics (SPEC.md 5.1, minimal subset). given_name, family_name, date_of_birth and phone_number hold
-- application-layer ciphertext ("v1:" + base64), never plaintext. Soft delete only: deleted_at marks the row.
-- No foreign key from appointment.patient_id yet (existing appointments are not required to reference a patient row).
CREATE TABLE patient (
    id            uuid          NOT NULL,
    clinic_id     uuid          NOT NULL,
    given_name    varchar(1024) NOT NULL,
    family_name   varchar(1024) NOT NULL,
    date_of_birth varchar(1024) NOT NULL,
    phone_number  varchar(1024),
    created_at    timestamptz   NOT NULL,
    updated_at    timestamptz   NOT NULL,
    deleted_at    timestamptz,
    version       bigint        NOT NULL,
    CONSTRAINT pk_patient PRIMARY KEY (id),
    CONSTRAINT ck_patient_deleted_after_created CHECK (deleted_at IS NULL OR deleted_at >= created_at)
);
