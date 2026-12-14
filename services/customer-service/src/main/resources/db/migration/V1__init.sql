CREATE TABLE customer (
    customer_id UUID         PRIMARY KEY,
    full_name   VARCHAR(100) NOT NULL,
    phone       VARCHAR(12)  NOT NULL,
    nic         VARCHAR(12)  NOT NULL,
    address     VARCHAR(250) NOT NULL,
    kyc_status  VARCHAR(20)  NOT NULL,
    created_at  TIMESTAMPTZ  NOT NULL,
    updated_at  TIMESTAMPTZ  NOT NULL,
    CONSTRAINT ck_customer_kyc_status CHECK (kyc_status IN ('NOT_SUBMITTED', 'VERIFIED', 'REJECTED'))
);
