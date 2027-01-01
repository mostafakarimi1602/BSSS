-- Migration 0002: Non-destructive conversion to server-side Coin Wallet, Anonymous Accounts,
-- Account Recovery, Monthly Subscriptions, and APK Build Reservation Ledger.
--
-- IMPORTANT: Preserves all Phase 10 tables (`purchase_transactions`, `vip_entitlements`,
-- `verification_challenges`, `rate_limit_buckets`) without destroying or converting existing data.
-- Old Phase 10 permanent VIP rows do NOT grant unlimited APK builds under the new wallet APIs.

CREATE TABLE IF NOT EXISTS users (
    id TEXT PRIMARY KEY,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'SUSPENDED')),
    recovery_code_hash TEXT NOT NULL,
    recovery_lookup_hash TEXT NOT NULL UNIQUE,
    recovery_hash_version INTEGER NOT NULL DEFAULT 1,
    account_version INTEGER NOT NULL DEFAULT 1 CHECK (account_version >= 1)
);

CREATE INDEX IF NOT EXISTS idx_users_status
    ON users(status);
CREATE INDEX IF NOT EXISTS idx_users_recovery_lookup
    ON users(recovery_lookup_hash);

CREATE TABLE IF NOT EXISTS auth_sessions (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    session_id TEXT NOT NULL UNIQUE,
    user_id TEXT NOT NULL,
    token_hash TEXT NOT NULL UNIQUE,
    account_version INTEGER NOT NULL CHECK (account_version >= 1),
    created_at TEXT NOT NULL,
    expires_at TEXT NOT NULL,
    revoked_at TEXT,
    last_used_at TEXT NOT NULL,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE RESTRICT
);

CREATE INDEX IF NOT EXISTS idx_auth_sessions_user_id
    ON auth_sessions(user_id);
CREATE INDEX IF NOT EXISTS idx_auth_sessions_token_hash
    ON auth_sessions(token_hash);

CREATE TABLE IF NOT EXISTS wallets (
    user_id TEXT PRIMARY KEY,
    coin_balance INTEGER NOT NULL DEFAULT 0 CHECK (coin_balance >= 0),
    reserved_balance INTEGER NOT NULL DEFAULT 0 CHECK (reserved_balance >= 0),
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE RESTRICT
);

CREATE TABLE IF NOT EXISTS coin_ledger (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id TEXT NOT NULL,
    transaction_type TEXT NOT NULL CHECK (
        transaction_type IN (
            'INITIAL_GRANT',
            'PURCHASE',
            'BUILD_RESERVATION',
            'BUILD_REFUND',
            'ADMIN_ADJUSTMENT'
        )
    ),
    amount INTEGER NOT NULL,
    balance_after INTEGER NOT NULL CHECK (balance_after >= 0),
    reference_id TEXT NOT NULL,
    idempotency_key TEXT NOT NULL UNIQUE,
    metadata_json TEXT,
    created_at TEXT NOT NULL,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE RESTRICT
);

CREATE INDEX IF NOT EXISTS idx_coin_ledger_user_created
    ON coin_ledger(user_id, id DESC);

CREATE TABLE IF NOT EXISTS wallet_purchases (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    transaction_id TEXT NOT NULL UNIQUE,
    purchase_token_hash TEXT NOT NULL UNIQUE,
    user_id TEXT NOT NULL,
    product_id TEXT NOT NULL CHECK (
        product_id IN ('BUY_COINS5', 'BUY_COINS9', 'BUY_COINS12', 'BUY_COINS16', 'BUY_MONTH')
    ),
    item_type TEXT NOT NULL CHECK (item_type IN ('inapp', 'subs')),
    package_name TEXT NOT NULL CHECK (package_name = 'com.barnamehsaz.app'),
    coins_granted INTEGER NOT NULL DEFAULT 0 CHECK (coins_granted >= 0),
    purchase_state INTEGER NOT NULL CHECK (purchase_state = 0),
    purchase_time INTEGER NOT NULL,
    verification_method TEXT NOT NULL CHECK (verification_method IN ('rsa_signature', 'rsa_and_myket_api')),
    verification_status TEXT NOT NULL CHECK (verification_status IN ('VERIFIED', 'REVOKED')),
    idempotency_key TEXT NOT NULL UNIQUE,
    created_at TEXT NOT NULL,
    updated_at TEXT NOT NULL,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE RESTRICT
);

CREATE INDEX IF NOT EXISTS idx_wallet_purchases_user_id
    ON wallet_purchases(user_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_wallet_purchases_product
    ON wallet_purchases(product_id);

CREATE TABLE IF NOT EXISTS user_subscriptions (
    user_id TEXT PRIMARY KEY,
    product_id TEXT NOT NULL CHECK (product_id = 'BUY_MONTH'),
    status TEXT NOT NULL CHECK (status IN ('ACTIVE', 'EXPIRED', 'REVOKED')),
    current_period_start TEXT NOT NULL,
    current_period_end TEXT NOT NULL,
    last_transaction_id TEXT NOT NULL,
    updated_at TEXT NOT NULL,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE RESTRICT
);

CREATE INDEX IF NOT EXISTS idx_user_subscriptions_status_end
    ON user_subscriptions(status, current_period_end);

CREATE TABLE IF NOT EXISTS build_reservations (
    reservation_id TEXT PRIMARY KEY,
    user_id TEXT NOT NULL,
    authorization_type TEXT NOT NULL CHECK (authorization_type IN ('COIN', 'SUBSCRIPTION')),
    reserved_coins INTEGER NOT NULL CHECK (reserved_coins IN (0, 1)),
    status TEXT NOT NULL CHECK (status IN ('RESERVED', 'COMPLETED', 'CANCELLED', 'EXPIRED')),
    idempotency_key TEXT NOT NULL UNIQUE,
    complete_idempotency_key TEXT UNIQUE,
    cancel_idempotency_key TEXT UNIQUE,
    expires_at TEXT NOT NULL,
    created_at TEXT NOT NULL,
    completed_at TEXT,
    cancelled_at TEXT,
    updated_at TEXT NOT NULL,
    FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE RESTRICT
);

CREATE INDEX IF NOT EXISTS idx_build_reservations_user_status
    ON build_reservations(user_id, status, expires_at);

CREATE TABLE IF NOT EXISTS wallet_challenges (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    challenge_hash TEXT NOT NULL UNIQUE,
    user_id TEXT,
    package_name TEXT NOT NULL CHECK (package_name = 'com.barnamehsaz.app'),
    product_id TEXT NOT NULL CHECK (
        product_id IN ('ANY', 'BUY_COINS5', 'BUY_COINS9', 'BUY_COINS12', 'BUY_COINS16', 'BUY_MONTH')
    ),
    expires_at TEXT NOT NULL,
    used_at TEXT,
    created_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_wallet_challenges_expires
    ON wallet_challenges(expires_at);
