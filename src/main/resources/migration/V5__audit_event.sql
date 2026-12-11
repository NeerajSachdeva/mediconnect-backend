-- Clinical audit events (SPEC.md 5.6). No PHI: opaque references only. Append-only: a trigger rejects UPDATE/DELETE
-- as a backstop; the application database role must additionally have no UPDATE/DELETE grant.
CREATE TABLE audit_event (
    id             uuid         NOT NULL,
    occurred_at    timestamptz  NOT NULL,
    actor_id       varchar(100) NOT NULL,
    actor_role     varchar(30)  NOT NULL,
    clinic_id      uuid         NOT NULL,
    action         varchar(50)  NOT NULL,
    resource_type  varchar(50)  NOT NULL,
    resource_id    uuid         NOT NULL,
    outcome        varchar(20)  NOT NULL,
    correlation_id uuid         NOT NULL,
    CONSTRAINT pk_audit_event PRIMARY KEY (id),
    CONSTRAINT ck_audit_outcome CHECK (outcome IN ('SUCCESS', 'DENIED', 'FAILURE'))
);

CREATE INDEX idx_audit_clinic_time ON audit_event (clinic_id, occurred_at, id);

CREATE FUNCTION audit_event_immutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'audit_event is append-only';
END;
$$;

CREATE TRIGGER trg_audit_event_immutable BEFORE UPDATE OR DELETE ON audit_event
    FOR EACH ROW EXECUTE FUNCTION audit_event_immutable();
