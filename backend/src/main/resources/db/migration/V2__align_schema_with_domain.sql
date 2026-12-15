-- Align V1 schema with the domain model.

-- executions: price/fee hold BASE-currency values (original_* hold native values)
ALTER TABLE executions
    ADD COLUMN base_currency CHAR(3)        NOT NULL,
    ADD COLUMN multiplier    NUMERIC(28,10) NOT NULL DEFAULT 1;
COMMENT ON COLUMN executions.price IS 'Per-unit price in base currency (original_price * fx_rate_to_base)';
COMMENT ON COLUMN executions.fee   IS 'Fee in base currency (original_fee * fx_rate_to_base)';
CREATE INDEX idx_executions_account_ticker ON executions (account_id, ticker, executed_at);

-- closed_trades: prices are base-currency values
ALTER TABLE closed_trades
    ADD COLUMN broker               VARCHAR(32)  NOT NULL,
    ADD COLUMN direction            VARCHAR(8)   NOT NULL,
    ADD COLUMN base_currency        CHAR(3)      NOT NULL,
    ADD COLUMN closing_execution_id VARCHAR(128) NOT NULL;
COMMENT ON COLUMN closed_trades.avg_entry_price IS 'Average entry price in base currency';
COMMENT ON COLUMN closed_trades.avg_exit_price  IS 'Exit price in base currency';
CREATE INDEX idx_closed_trades_ticker ON closed_trades (ticker);

-- cash_transactions: keep the FX rate used for amount_base
ALTER TABLE cash_transactions
    ADD COLUMN fx_rate_to_base NUMERIC(28,10) NOT NULL,
    ADD COLUMN base_currency   CHAR(3)        NOT NULL;
CREATE INDEX idx_cash_tx_account_settled ON cash_transactions (account_id, settled_at);

-- sync_runs: runs belong to an account
ALTER TABLE sync_runs
    ADD COLUMN account_id UUID NOT NULL REFERENCES broker_accounts(id);
CREATE INDEX idx_sync_runs_account_started ON sync_runs (account_id, started_at DESC);
