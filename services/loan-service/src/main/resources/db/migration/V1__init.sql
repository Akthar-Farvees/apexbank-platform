CREATE TABLE loan (
    id                    UUID          PRIMARY KEY,
    customer_id           UUID          NOT NULL,
    amount                NUMERIC(19,2) NOT NULL,
    term_months           INTEGER       NOT NULL,
    purpose               VARCHAR(200)  NOT NULL,
    -- The repayment terms of a granted loan; empty for a rejected one
    interest_rate_monthly NUMERIC(7,5),
    total_repayable       NUMERIC(19,2),
    monthly_installment   NUMERIC(19,2),
    status                VARCHAR(25)   NOT NULL,
    decision_reasons      VARCHAR(100)  NOT NULL,
    idempotency_key       VARCHAR(100)  NOT NULL,
    request_hash          VARCHAR(64)   NOT NULL,
    created_at            TIMESTAMPTZ   NOT NULL,
    updated_at            TIMESTAMPTZ   NOT NULL,
    version               BIGINT        NOT NULL,
    CONSTRAINT uq_loan_idempotency UNIQUE (customer_id, idempotency_key),
    CONSTRAINT ck_loan_amount CHECK (amount > 0),
    CONSTRAINT ck_loan_term CHECK (term_months > 0),
    CONSTRAINT ck_loan_status CHECK (status IN
        ('SUBMITTED', 'APPROVED', 'REJECTED', 'DISBURSEMENT_PENDING', 'DISBURSED')),
    CONSTRAINT ck_loan_reasons CHECK ((status = 'REJECTED') = (decision_reasons <> '')),
    CONSTRAINT ck_loan_repayment CHECK (status = 'REJECTED' OR (interest_rate_monthly IS NOT NULL
        AND total_repayable IS NOT NULL AND monthly_installment IS NOT NULL))
);

-- One active loan per customer, however many applications arrive at once
CREATE UNIQUE INDEX uq_loan_active ON loan (customer_id)
    WHERE status IN ('SUBMITTED', 'APPROVED', 'DISBURSEMENT_PENDING', 'DISBURSED');

CREATE INDEX ix_loan_newest ON loan (customer_id, created_at DESC, id DESC);

-- What the retry job looks through
CREATE INDEX ix_loan_due ON loan (updated_at) WHERE status IN ('APPROVED', 'DISBURSEMENT_PENDING');
