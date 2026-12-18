-- Credentials for any broker: every secret field in one AES-256-GCM encrypted JSON object, the non-secret
-- fields (e.g. the IBKR Flex Query ID) as a plain JSON object, and an expiry date only for brokers whose
-- credentials expire. Rows saved before this migration keep their encrypted IBKR token as it is; the
-- application reads such a value as {"token": ...} and rewrites it on the next save.
ALTER TABLE broker_credentials RENAME COLUMN token_ciphertext TO secrets_ciphertext;
ALTER TABLE broker_credentials ADD COLUMN settings TEXT NOT NULL DEFAULT '{}';
UPDATE broker_credentials SET settings = json_build_object('queryId', query_id)::text WHERE query_id IS NOT NULL;
ALTER TABLE broker_credentials DROP COLUMN query_id;
ALTER TABLE broker_credentials RENAME COLUMN token_expires_on TO expires_on;
ALTER TABLE broker_credentials ALTER COLUMN expires_on DROP NOT NULL;
