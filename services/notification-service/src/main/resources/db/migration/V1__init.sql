CREATE TABLE notification (
    id           UUID         PRIMARY KEY,
    customer_id  UUID         NOT NULL,
    type         VARCHAR(30)  NOT NULL,
    title        VARCHAR(120) NOT NULL,
    message      VARCHAR(500) NOT NULL,
    reference_id UUID         NOT NULL,
    created_at   TIMESTAMPTZ  NOT NULL,
    -- One notification per event, however often it is delivered
    CONSTRAINT uq_notification_event UNIQUE (customer_id, type, reference_id),
    CONSTRAINT ck_notification_type CHECK (type IN
        ('LOAN_APPROVED', 'LOAN_REJECTED', 'LOAN_DISBURSED', 'PAYMENT_SENT', 'PAYMENT_RECEIVED'))
);

CREATE INDEX ix_notification_newest ON notification (customer_id, created_at DESC, id DESC);

CREATE TABLE audit_record (
    id           UUID        PRIMARY KEY,
    event_type   VARCHAR(50) NOT NULL,
    customer_id  UUID        NOT NULL,
    reference_id UUID        NOT NULL,
    payload      JSONB       NOT NULL,
    occurred_at  TIMESTAMPTZ NOT NULL
);

CREATE INDEX ix_audit_record_customer ON audit_record (customer_id, occurred_at);

CREATE FUNCTION reject_audit_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'audit_record is append-only: % is not allowed', TG_OP;
END
$$;

-- Per statement, so that it also fires for a statement that matches no row. TRUNCATE skips row triggers.
CREATE TRIGGER audit_record_append_only
    BEFORE UPDATE OR DELETE OR TRUNCATE ON audit_record
    FOR EACH STATEMENT EXECUTE FUNCTION reject_audit_change();
