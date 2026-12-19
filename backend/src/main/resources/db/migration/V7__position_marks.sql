-- The broker's latest mark price per held instrument, replaced on every sync that reports positions
-- (IBKR: the Flex query's Open Positions section). Used to value open positions (current price, unrealized P/L).
CREATE TABLE position_marks (
    account_id       UUID           NOT NULL REFERENCES broker_accounts(id) ON DELETE CASCADE,
    ticker           VARCHAR(32)    NOT NULL,
    mark_price       NUMERIC(28,10) NOT NULL,
    currency         CHAR(3)        NOT NULL,
    mark_price_base  NUMERIC(28,10) NOT NULL,
    marked_at        TIMESTAMPTZ    NOT NULL,
    PRIMARY KEY (account_id, ticker)
);
