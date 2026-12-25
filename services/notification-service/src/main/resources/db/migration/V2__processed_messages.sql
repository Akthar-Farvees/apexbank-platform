-- Queue messages already handled. SQS delivers at least once; a message ID found here is not handled again.
CREATE TABLE processed_messages (
    message_id   VARCHAR(100) PRIMARY KEY,
    processed_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
