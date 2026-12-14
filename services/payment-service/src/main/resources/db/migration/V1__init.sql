CREATE TABLE wallet (
    id          UUID          PRIMARY KEY,
    customer_id UUID,
    type        VARCHAR(10)   NOT NULL,
    currency    VARCHAR(3)    NOT NULL,
    balance     NUMERIC(19,2) NOT NULL,
    version     BIGINT        NOT NULL,
    created_at  TIMESTAMPTZ   NOT NULL,
    CONSTRAINT uq_wallet_customer UNIQUE (customer_id),
    CONSTRAINT ck_wallet_type CHECK (type IN ('CUSTOMER', 'SYSTEM')),
    CONSTRAINT ck_wallet_owner CHECK ((type = 'CUSTOMER') = (customer_id IS NOT NULL)),
    CONSTRAINT ck_wallet_currency CHECK (currency = 'LKR'),
    CONSTRAINT ck_wallet_balance CHECK (type <> 'CUSTOMER' OR balance >= 0)
);

CREATE TABLE ledger_transaction (
    id              UUID         PRIMARY KEY,
    type            VARCHAR(20)  NOT NULL,
    -- The loan for a disbursement, the transaction itself for a transfer
    reference_id    UUID         NOT NULL,
    idempotency_key VARCHAR(100) NOT NULL,
    note            VARCHAR(140),
    created_at      TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ck_ledger_transaction_type CHECK (type IN ('TRANSFER', 'DISBURSEMENT'))
);

-- One disbursement per loan, whatever the Idempotency-Key and long after its record is purged
CREATE UNIQUE INDEX uq_disbursement_per_loan ON ledger_transaction (reference_id) WHERE type = 'DISBURSEMENT';

CREATE TABLE ledger_entry (
    id             UUID          PRIMARY KEY,
    transaction_id UUID          NOT NULL REFERENCES ledger_transaction (id),
    wallet_id      UUID          NOT NULL REFERENCES wallet (id),
    direction      VARCHAR(6)    NOT NULL,
    amount         NUMERIC(19,2) NOT NULL,
    created_at     TIMESTAMPTZ   NOT NULL,
    -- At most one debit and one credit per transaction
    CONSTRAINT uq_ledger_entry_direction UNIQUE (transaction_id, direction),
    CONSTRAINT ck_ledger_entry_direction CHECK (direction IN ('DEBIT', 'CREDIT')),
    CONSTRAINT ck_ledger_entry_amount CHECK (amount > 0)
);

CREATE INDEX ix_ledger_entry_history ON ledger_entry (wallet_id, created_at DESC, id DESC);

CREATE TABLE idempotency_record (
    idempotency_key VARCHAR(100) NOT NULL,
    caller_id       UUID         NOT NULL,
    request_hash    VARCHAR(64)  NOT NULL,
    -- Empty only inside the transaction that claims the key
    response_status INTEGER,
    response_body   TEXT,
    created_at      TIMESTAMPTZ  NOT NULL,
    PRIMARY KEY (idempotency_key, caller_id)
);

-- LOAN_POOL, the wallet that every disbursement is paid from
INSERT INTO wallet (id, customer_id, type, currency, balance, version, created_at)
VALUES ('00000000-0000-0000-0000-000000000001', NULL, 'SYSTEM', 'LKR', 100000000.00, 0, now());
