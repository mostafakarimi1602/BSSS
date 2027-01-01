-- Migration 0003 (Phase 10.2.1): Backward-compatible purchase-bound recovery challenges.
--
-- Adds a nullable `bound_purchase_token_hash` column to `wallet_challenges` so that
-- fresh recovery challenges issued for expired paid Myket purchases are bound at the
-- database level to a single hashed purchaseToken, in addition to (user_id, product_id,
-- package_name, expires_at, single-use).
--
-- Preserves all existing tables, rows, and migrations 0001 and 0002 without modification.

ALTER TABLE wallet_challenges
    ADD COLUMN bound_purchase_token_hash TEXT;

CREATE INDEX IF NOT EXISTS idx_wallet_challenges_recovery_lookup
    ON wallet_challenges(user_id, product_id, package_name, bound_purchase_token_hash, used_at);
