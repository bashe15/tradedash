CREATE TABLE broker_accounts (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    broker_type    VARCHAR(32)  NOT NULL,
    account_alias  VARCHAR(128) NOT NULL,
    base_currency  CHAR(3)      NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);

CREATE TABLE executions (
    id                     UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    account_id             UUID           NOT NULL REFERENCES broker_accounts(id),
    broker                 VARCHAR(32)    NOT NULL,
    external_execution_id  VARCHAR(128)   NOT NULL,
    ticker                 VARCHAR(32)    NOT NULL,
    isin                   VARCHAR(12),
    asset_class            VARCHAR(32)    NOT NULL,
    side                   VARCHAR(8)     NOT NULL,
    quantity               NUMERIC(28,10) NOT NULL,
    price                  NUMERIC(28,10) NOT NULL,
    fee                    NUMERIC(28,10) NOT NULL DEFAULT 0,
    original_currency      CHAR(3)        NOT NULL,
    original_price         NUMERIC(28,10) NOT NULL,
    original_fee           NUMERIC(28,10) NOT NULL DEFAULT 0,
    fx_rate_to_base        NUMERIC(28,10) NOT NULL,
    executed_at            TIMESTAMPTZ    NOT NULL,
    CONSTRAINT uq_executions_broker_ext UNIQUE (broker, external_execution_id)
);
CREATE INDEX idx_executions_account_time ON executions (account_id, executed_at);

CREATE TABLE closed_trades (
    id                        UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    account_id                UUID           NOT NULL REFERENCES broker_accounts(id),
    ticker                    VARCHAR(32)    NOT NULL,
    entry_time                TIMESTAMPTZ    NOT NULL,
    exit_time                 TIMESTAMPTZ    NOT NULL,
    quantity                  NUMERIC(28,10) NOT NULL,
    avg_entry_price           NUMERIC(28,10) NOT NULL,
    avg_exit_price            NUMERIC(28,10) NOT NULL,
    total_fees_base           NUMERIC(28,10) NOT NULL,
    realized_pnl_base         NUMERIC(28,10) NOT NULL,
    holding_duration_seconds  BIGINT         NOT NULL
);
CREATE INDEX idx_closed_trades_account_exit ON closed_trades (account_id, exit_time);

CREATE TABLE cash_transactions (
    id               UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    account_id       UUID           NOT NULL REFERENCES broker_accounts(id),
    broker           VARCHAR(32)    NOT NULL,
    external_tx_id   VARCHAR(128)   NOT NULL,
    tx_type          VARCHAR(32)    NOT NULL,
    ticker           VARCHAR(32),
    amount_original  NUMERIC(28,10) NOT NULL,
    currency         CHAR(3)        NOT NULL,
    amount_base      NUMERIC(28,10) NOT NULL,
    settled_at       TIMESTAMPTZ    NOT NULL,
    CONSTRAINT uq_cash_tx_broker_ext UNIQUE (broker, external_tx_id)
);

CREATE TABLE sync_runs (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    broker            VARCHAR(32) NOT NULL,
    status            VARCHAR(16) NOT NULL,
    records_fetched   INTEGER     NOT NULL DEFAULT 0,
    records_inserted  INTEGER     NOT NULL DEFAULT 0,
    error_message     TEXT,
    started_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    finished_at       TIMESTAMPTZ
);
