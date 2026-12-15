-- Broker API credentials per account. The token is AES-256-GCM encrypted by the application
-- (key: CREDENTIALS_ENCRYPTION_KEY) and never stored or returned in plain text.
CREATE TABLE broker_credentials (
    account_id          UUID         PRIMARY KEY REFERENCES broker_accounts(id) ON DELETE CASCADE,
    token_ciphertext    BYTEA        NOT NULL,
    query_id            VARCHAR(64),
    external_account_id VARCHAR(64),
    token_expires_on    DATE         NOT NULL,
    created_at          TIMESTAMPTZ  NOT NULL,
    updated_at          TIMESTAMPTZ  NOT NULL
);
