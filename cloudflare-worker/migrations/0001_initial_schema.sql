-- Migration 0001: Initial schema for BarnamehSaz server-side Myket VIP verification
-- Strictly minimal schema: NO raw purchase tokens, NO hardware IDs, NO personal info.

CREATE TABLE IF NOT EXISTS purchase_transactions (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    transaction_id TEXT NOT NULL UNIQUE,
    purchase_token_hash TEXT NOT NULL UNIQUE,
    product_id TEXT NOT NULL CHECK (product_id = 'BUY_VIP'),
    package_name TEXT NOT NULL CHECK (package_name = 'com.barnamehsaz.app'),
    purchase_state INTEGER NOT NULL CHECK (purchase_state = 0),
    purchase_time INTEGER NOT NULL,
    verification_method TEXT NOT NULL CHECK (verification_method IN ('rsa_signature', 'rsa_and_myket_api')),
    verification_status TEXT NOT NULL CHECK (verification_status IN ('VERIFIED', 'REVOKED')),
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_purchase_tx_token_hash
    ON purchase_transactions(purchase_token_hash);
CREATE INDEX IF NOT EXISTS idx_purchase_tx_status
    ON purchase_transactions(verification_status);

CREATE TABLE IF NOT EXISTS vip_entitlements (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    entitlement_id TEXT NOT NULL UNIQUE,
    transaction_id TEXT NOT NULL UNIQUE,
    product_id TEXT NOT NULL CHECK (product_id = 'BUY_VIP'),
    package_name TEXT NOT NULL CHECK (package_name = 'com.barnamehsaz.app'),
    status TEXT NOT NULL CHECK (status IN ('ACTIVE', 'REVOKED')),
    issued_at TEXT NOT NULL,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL,
    FOREIGN KEY (transaction_id) REFERENCES purchase_transactions(transaction_id) ON DELETE RESTRICT
);

CREATE INDEX IF NOT EXISTS idx_vip_entitlements_status
    ON vip_entitlements(status);

CREATE TABLE IF NOT EXISTS verification_challenges (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    challenge_hash TEXT NOT NULL UNIQUE,
    package_name TEXT NOT NULL CHECK (package_name = 'com.barnamehsaz.app'),
    product_id TEXT NOT NULL CHECK (product_id = 'BUY_VIP'),
    expires_at TEXT NOT NULL,
    used_at TEXT,
    created_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_challenges_expires_at
    ON verification_challenges(expires_at);

CREATE TABLE IF NOT EXISTS rate_limit_buckets (
    bucket_key TEXT PRIMARY KEY,
    window_start_epoch INTEGER NOT NULL,
    request_count INTEGER NOT NULL CHECK (request_count >= 0),
    updated_at TEXT NOT NULL
);
