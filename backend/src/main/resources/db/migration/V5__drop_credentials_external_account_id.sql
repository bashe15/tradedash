-- The IBKR account number is no longer stored: each Flex query must cover exactly one IBKR account.
ALTER TABLE broker_credentials DROP COLUMN external_account_id;
