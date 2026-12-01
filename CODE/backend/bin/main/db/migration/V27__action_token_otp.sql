-- FE-BE integration: email verification, password reset and staff setup use a 6-digit code (OTP)
-- typed into the Android app instead of an e-mailed link token.
-- A 6-digit code is not globally unique, so the hash is no longer UNIQUE; it is salted with the account id
-- and the current code is looked up by (account, purpose) through ux_action_current.
ALTER TABLE account_action_token DROP CONSTRAINT IF EXISTS account_action_token_token_hash_key;
CREATE INDEX ix_action_token_hash ON account_action_token(token_hash);
ALTER TABLE account_action_token ADD COLUMN failed_attempts integer NOT NULL DEFAULT 0 CHECK (failed_attempts >= 0);
