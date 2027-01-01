import type { D1Database } from "./types.ts";
import {
  DEFAULT_SESSION_TTL_DAYS,
  INITIAL_FREE_COINS,
  MONTHLY_SUBSCRIPTION_DURATION_DAYS,
  MONTHLY_SUBSCRIPTION_PRODUCT_ID,
  WALLET_ITEM_TYPE_INAPP,
  coinAmountForProduct,
  type AuthSessionRow,
  type BarnamehSazWalletProductId,
  type BuildReservationRow,
  type CoinLedgerRow,
  type UserRow,
  type UserSubscriptionRow,
  type WalletPurchaseRow,
  type WalletRow,
} from "./walletTypes.ts";
import { generateOpaqueId, generateSessionToken, hashSessionToken } from "./security.ts";

export interface AuthenticatedContext {
  user: UserRow;
  session: AuthSessionRow;
}

export async function createAnonymousAccount(params: {
  db: D1Database;
  recoveryCodeHash: string;
  recoveryLookupHash: string;
  recoveryHashVersion: number;
  sessionTtlDays?: number;
  nowMs?: number;
}): Promise<{
  userId: string;
  sessionToken: string;
  sessionExpiresAt: string;
  coinBalance: number;
  createdAt: string;
}> {
  const now = params.nowMs ?? Date.now();
  const nowIso = new Date(now).toISOString();
  const ttlDays = params.sessionTtlDays ?? DEFAULT_SESSION_TTL_DAYS;
  const expiresIso = new Date(now + ttlDays * 86_400_000).toISOString();

  const userId = generateOpaqueId("usr", 12);
  const sessionId = generateOpaqueId("ses", 12);
  const sessionToken = generateSessionToken();
  const tokenHash = await hashSessionToken(sessionToken);

  await params.db.batch([
    params.db
      .prepare(
        `INSERT INTO users (id, created_at, updated_at, status, recovery_code_hash, recovery_lookup_hash, recovery_hash_version, account_version)
         VALUES (?, ?, ?, 'ACTIVE', ?, ?, ?, 1)`
      )
      .bind(userId, nowIso, nowIso, params.recoveryCodeHash, params.recoveryLookupHash, params.recoveryHashVersion),
    params.db
      .prepare(
        `INSERT INTO wallets (user_id, coin_balance, reserved_balance, created_at, updated_at)
         VALUES (?, ?, 0, ?, ?)`
      )
      .bind(userId, INITIAL_FREE_COINS, nowIso, nowIso),
    params.db
      .prepare(
        `INSERT INTO coin_ledger (user_id, transaction_type, amount, balance_after, reference_id, idempotency_key, metadata_json, created_at)
         VALUES (?, 'INITIAL_GRANT', ?, ?, ?, ?, ?, ?)`
      )
      .bind(
        userId,
        INITIAL_FREE_COINS,
        INITIAL_FREE_COINS,
        userId,
        `initial_grant:${userId}`,
        JSON.stringify({ source: "anonymous_signup" }),
        nowIso
      ),
    params.db
      .prepare(
        `INSERT INTO auth_sessions (session_id, user_id, token_hash, account_version, created_at, expires_at, revoked_at, last_used_at)
         VALUES (?, ?, ?, 1, ?, ?, NULL, ?)`
      )
      .bind(sessionId, userId, tokenHash, nowIso, expiresIso, nowIso),
  ]);

  return {
    userId,
    sessionToken,
    sessionExpiresAt: expiresIso,
    coinBalance: INITIAL_FREE_COINS,
    createdAt: nowIso,
  };
}

export async function findUserByRecoveryLookup(
  db: D1Database,
  recoveryLookupHash: string
): Promise<UserRow | null> {
  return await db
    .prepare(
      `SELECT id, created_at, updated_at, status, recovery_code_hash, recovery_lookup_hash, recovery_hash_version, account_version
       FROM users
       WHERE recovery_lookup_hash = ?
       LIMIT 1`
    )
    .bind(recoveryLookupHash)
    .first<UserRow>();
}

/**
 * Rotates all active sessions for the user on account recovery so any old stolen/lost token is invalidated.
 */
export async function rotateSessionOnRecovery(params: {
  db: D1Database;
  userId: string;
  sessionTtlDays?: number;
  nowMs?: number;
}): Promise<{ sessionToken: string; sessionExpiresAt: string; accountVersion: number }> {
  const now = params.nowMs ?? Date.now();
  const nowIso = new Date(now).toISOString();
  const ttlDays = params.sessionTtlDays ?? DEFAULT_SESSION_TTL_DAYS;
  const expiresIso = new Date(now + ttlDays * 86_400_000).toISOString();
  const sessionId = generateOpaqueId("ses", 12);
  const sessionToken = generateSessionToken();
  const tokenHash = await hashSessionToken(sessionToken);

  await params.db.batch([
    params.db
      .prepare(`UPDATE users SET account_version = account_version + 1, updated_at = ? WHERE id = ?`)
      .bind(nowIso, params.userId),
    params.db
      .prepare(`UPDATE auth_sessions SET revoked_at = ? WHERE user_id = ? AND revoked_at IS NULL`)
      .bind(nowIso, params.userId),
    params.db
      .prepare(
        `INSERT INTO auth_sessions (session_id, user_id, token_hash, account_version, created_at, expires_at, revoked_at, last_used_at)
         SELECT ?, ?, ?, account_version, ?, ?, NULL, ?
         FROM users WHERE id = ?`
      )
      .bind(sessionId, params.userId, tokenHash, nowIso, expiresIso, nowIso, params.userId),
  ]);

  const user = await dbGetUser(params.db, params.userId);
  if (!user) throw new Error("User vanished during session rotation");

  return {
    sessionToken,
    sessionExpiresAt: expiresIso,
    accountVersion: user.account_version,
  };
}

export async function dbGetUser(db: D1Database, userId: string): Promise<UserRow | null> {
  return await db
    .prepare(
      `SELECT id, created_at, updated_at, status, recovery_code_hash, recovery_lookup_hash, recovery_hash_version, account_version
       FROM users WHERE id = ? LIMIT 1`
    )
    .bind(userId)
    .first<UserRow>();
}

export async function authenticateBearerToken(
  db: D1Database,
  rawToken: string,
  nowMs?: number
): Promise<AuthenticatedContext | null> {
  const token = rawToken.trim();
  if (!token || !token.startsWith("bsz_at_") || token.length < 32) return null;
  const nowIso = new Date(nowMs ?? Date.now()).toISOString();
  const tokenHash = await hashSessionToken(token);

  const session = await db
    .prepare(
      `SELECT id, session_id, user_id, token_hash, account_version, created_at, expires_at, revoked_at, last_used_at
       FROM auth_sessions
       WHERE token_hash = ?
       LIMIT 1`
    )
    .bind(tokenHash)
    .first<AuthSessionRow>();

  if (!session || session.revoked_at !== null || session.expires_at <= nowIso) {
    return null;
  }

  const user = await dbGetUser(db, session.user_id);
  if (!user || user.status !== "ACTIVE" || user.account_version !== session.account_version) {
    return null;
  }

  await db
    .prepare(`UPDATE auth_sessions SET last_used_at = ? WHERE id = ?`)
    .bind(nowIso, session.id)
    .run();

  return { user, session };
}

export async function getWalletForUser(db: D1Database, userId: string): Promise<WalletRow | null> {
  return await db
    .prepare(
      `SELECT user_id, coin_balance, reserved_balance, created_at, updated_at
       FROM wallets WHERE user_id = ? LIMIT 1`
    )
    .bind(userId)
    .first<WalletRow>();
}

export async function getEffectiveSubscriptionForUser(
  db: D1Database,
  userId: string,
  nowMs?: number
): Promise<{
  status: "NONE" | "ACTIVE" | "EXPIRED" | "REVOKED";
  start: string | null;
  end: string | null;
  unlimitedBuilds: boolean;
}> {
  const row = await db
    .prepare(
      `SELECT user_id, product_id, status, current_period_start, current_period_end, last_transaction_id, updated_at
       FROM user_subscriptions WHERE user_id = ? LIMIT 1`
    )
    .bind(userId)
    .first<UserSubscriptionRow>();

  if (!row) {
    return { status: "NONE", start: null, end: null, unlimitedBuilds: false };
  }
  const nowIso = new Date(nowMs ?? Date.now()).toISOString();
  if (row.status === "REVOKED") {
    return {
      status: "REVOKED",
      start: row.current_period_start,
      end: row.current_period_end,
      unlimitedBuilds: false,
    };
  }
  if (row.status === "ACTIVE" && row.current_period_end > nowIso) {
    return {
      status: "ACTIVE",
      start: row.current_period_start,
      end: row.current_period_end,
      unlimitedBuilds: true,
    };
  }
  if (row.status === "ACTIVE" && row.current_period_end <= nowIso) {
    await db
      .prepare(`UPDATE user_subscriptions SET status = 'EXPIRED', updated_at = ? WHERE user_id = ? AND status = 'ACTIVE'`)
      .bind(nowIso, userId)
      .run();
  }
  return {
    status: "EXPIRED",
    start: row.current_period_start,
    end: row.current_period_end,
    unlimitedBuilds: false,
  };
}

export async function listLedgerForUser(params: {
  db: D1Database;
  userId: string;
  limit: number;
  offset: number;
}): Promise<{ entries: CoinLedgerRow[]; total: number }> {
  const countRow = await params.db
    .prepare(`SELECT COUNT(*) AS cnt FROM coin_ledger WHERE user_id = ?`)
    .bind(params.userId)
    .first<{ cnt: number }>();

  const rows = await params.db
    .prepare(
      `SELECT id, user_id, transaction_type, amount, balance_after, reference_id, idempotency_key, metadata_json, created_at
       FROM coin_ledger
       WHERE user_id = ?
       ORDER BY id DESC
       LIMIT ? OFFSET ?`
    )
    .bind(params.userId, params.limit, params.offset)
    .all<CoinLedgerRow>();

  return {
    entries: rows.results ?? [],
    total: Number(countRow?.cnt ?? 0),
  };
}

export async function findWalletPurchase(
  db: D1Database,
  transactionId: string,
  purchaseTokenHash: string
): Promise<WalletPurchaseRow | null> {
  return await db
    .prepare(
      `SELECT id, transaction_id, purchase_token_hash, user_id, product_id, item_type,
              package_name, coins_granted, purchase_state, purchase_time,
              verification_method, verification_status, idempotency_key, created_at, updated_at
       FROM wallet_purchases
       WHERE transaction_id = ? OR purchase_token_hash = ?
       LIMIT 1`
    )
    .bind(transactionId, purchaseTokenHash)
    .first<WalletPurchaseRow>();
}

function isUniqueConstraintError(err: unknown): boolean {
  const msg = err instanceof Error ? err.message : String(err ?? "");
  return /UNIQUE constraint failed/i.test(msg);
}

function isCheckConstraintError(err: unknown): boolean {
  const msg = err instanceof Error ? err.message : String(err ?? "");
  return /CHECK constraint failed/i.test(msg);
}

function isNotNullConstraintError(err: unknown): boolean {
  const msg = err instanceof Error ? err.message : String(err ?? "");
  return /NOT NULL constraint failed/i.test(msg);
}

export type ChallengeValidationStatus =
  | "valid"
  | "missing"
  | "user_mismatch"
  | "product_mismatch"
  | "package_mismatch"
  | "purchase_mismatch"
  | "expired"
  | "reused";

export async function inspectWalletChallenge(params: {
  db: D1Database;
  challengeRaw: string;
  userId: string;
  productId: string;
  packageName: string;
  purchaseTokenHash?: string;
  nowMs?: number;
}): Promise<{
  status: ChallengeValidationStatus;
  challengeHash: string;
  boundPurchaseTokenHash: string | null;
}> {
  const raw = params.challengeRaw.trim();
  const hash = await (await import("./crypto.ts")).sha256Hex(raw);
  if (!raw.startsWith("bsz_ch_")) {
    return { status: "missing", challengeHash: hash, boundPurchaseTokenHash: null };
  }
  const nowIso = new Date(params.nowMs ?? Date.now()).toISOString();
  const row = await params.db
    .prepare(
      `SELECT id, user_id, package_name, product_id, expires_at, used_at, bound_purchase_token_hash
       FROM wallet_challenges
       WHERE challenge_hash = ?
       LIMIT 1`
    )
    .bind(hash)
    .first<{
      id: number;
      user_id: string | null;
      package_name: string;
      product_id: string;
      expires_at: string;
      used_at: string | null;
      bound_purchase_token_hash: string | null;
    }>();

  if (!row) return { status: "missing", challengeHash: hash, boundPurchaseTokenHash: null };
  const bound = row.bound_purchase_token_hash ?? null;
  if (row.used_at !== null) return { status: "reused", challengeHash: hash, boundPurchaseTokenHash: bound };
  if (row.user_id !== params.userId) return { status: "user_mismatch", challengeHash: hash, boundPurchaseTokenHash: bound };
  if (row.package_name !== params.packageName) return { status: "package_mismatch", challengeHash: hash, boundPurchaseTokenHash: bound };
  if (row.product_id !== params.productId) return { status: "product_mismatch", challengeHash: hash, boundPurchaseTokenHash: bound };
  if (bound && params.purchaseTokenHash && bound !== params.purchaseTokenHash) {
    return { status: "purchase_mismatch", challengeHash: hash, boundPurchaseTokenHash: bound };
  }
  if (row.expires_at <= nowIso) return { status: "expired", challengeHash: hash, boundPurchaseTokenHash: bound };
  return { status: "valid", challengeHash: hash, boundPurchaseTokenHash: bound };
}

/**
 * Atomically records a verified BarnamehSaz purchase (coins or BUY_MONTH 30-day entitlement)
 * using a single Cloudflare D1 `db.batch()` SQLite transaction.
 *
 * Guarantees:
 * - No partial writes: purchase row, wallet balance update, coin ledger insert (or subscription upsert),
 *   and optional single-use challenge consumption commit or roll back ALL together.
 * - Same transaction is NEVER credited twice (UNIQUE constraints on transaction_id, purchase_token_hash, idempotency_key).
 * - Same transaction can NEVER be credited to a second account (returns "cross_account").
 * - Repeated restores/verifies of BUY_MONTH NEVER add extra subscription days.
 * - BUY_MONTH strictly enforces `item_type = "inapp"` only (no auto-renewing `"subs"`).
 */
export async function applyVerifiedWalletPurchase(params: {
  db: D1Database;
  userId: string;
  transactionId: string;
  purchaseTokenHash: string;
  productId: BarnamehSazWalletProductId;
  itemType: "inapp";
  packageName: string;
  purchaseTime: number;
  verificationMethod: "rsa_signature" | "rsa_and_myket_api";
  challengeHashToConsume?: string | null;
  nowMs?: number;
}): Promise<
  | { outcome: "credited"; purchase: WalletPurchaseRow; coinsGranted: number; coinBalance: number; alreadyProcessed: boolean }
  | { outcome: "subscription_updated"; purchase: WalletPurchaseRow; subscriptionStart: string; subscriptionEnd: string; alreadyProcessed: boolean }
  | { outcome: "cross_account" }
  | { outcome: "revoked" }
  | { outcome: "invalid_challenge"; reason: ChallengeValidationStatus }
> {
  if (params.itemType !== WALLET_ITEM_TYPE_INAPP) {
    throw new Error("Only item_type 'inapp' is permitted for wallet purchases.");
  }

  const now = params.nowMs ?? Date.now();
  const nowIso = new Date(now).toISOString();

  const existing = await findWalletPurchase(params.db, params.transactionId, params.purchaseTokenHash);
  if (existing) {
    return await buildExistingPurchaseResult(params.db, existing, params.userId, now, nowIso);
  }

  const coinsToGrant = coinAmountForProduct(params.productId);
  const idempotencyKey = `purchase:${params.transactionId}`;
  const isSubscription = params.productId === MONTHLY_SUBSCRIPTION_PRODUCT_ID;
  const freshEndIso = new Date(now + MONTHLY_SUBSCRIPTION_DURATION_DAYS * 86_400_000).toISOString();

  const statements = [];

  if (params.challengeHashToConsume) {
    // Step 1: Consume single-use server challenge atomically bound to user_id, product_id, package_name,
    // optional bound_purchase_token_hash (for recovery challenges), and expiry.
    statements.push(
      params.db
        .prepare(
          `UPDATE wallet_challenges
           SET used_at = ?
           WHERE challenge_hash = ?
             AND user_id = ?
             AND product_id = ?
             AND package_name = ?
             AND (bound_purchase_token_hash IS NULL OR bound_purchase_token_hash = ?)
             AND used_at IS NULL
             AND expires_at > ?`
        )
        .bind(
          nowIso,
          params.challengeHashToConsume,
          params.userId,
          params.productId,
          params.packageName,
          params.purchaseTokenHash,
          nowIso
        )
    );
    // Step 2: Insert purchase ONLY if Step 1 actually marked THIS challenge used at `nowIso`.
    // If Step 1 matched 0 rows (expired/reused/wrong user/product/package/purchase), subquery yields NULL,
    // violating updated_at NOT NULL and rolling back the entire D1 batch atomically.
    statements.push(
      params.db
        .prepare(
          `INSERT INTO wallet_purchases (
             transaction_id, purchase_token_hash, user_id, product_id, item_type,
             package_name, coins_granted, purchase_state, purchase_time,
             verification_method, verification_status, idempotency_key, created_at, updated_at
           ) VALUES (
             ?, ?, ?, ?, 'inapp', ?, ?, 0, ?, ?, 'VERIFIED', ?, ?,
             (SELECT used_at FROM wallet_challenges
              WHERE challenge_hash = ? AND user_id = ? AND product_id = ? AND package_name = ?
                AND (bound_purchase_token_hash IS NULL OR bound_purchase_token_hash = ?)
                AND used_at = ?)
           )`
        )
        .bind(
          params.transactionId,
          params.purchaseTokenHash,
          params.userId,
          params.productId,
          params.packageName,
          coinsToGrant,
          params.purchaseTime,
          params.verificationMethod,
          idempotencyKey,
          nowIso,
          params.challengeHashToConsume,
          params.userId,
          params.productId,
          params.packageName,
          params.purchaseTokenHash,
          nowIso
        )
    );
  } else {
    statements.push(
      params.db
        .prepare(
          `INSERT INTO wallet_purchases (
             transaction_id, purchase_token_hash, user_id, product_id, item_type,
             package_name, coins_granted, purchase_state, purchase_time,
             verification_method, verification_status, idempotency_key, created_at, updated_at
           ) VALUES (?, ?, ?, ?, 'inapp', ?, ?, 0, ?, ?, 'VERIFIED', ?, ?, ?)`
        )
        .bind(
          params.transactionId,
          params.purchaseTokenHash,
          params.userId,
          params.productId,
          params.packageName,
          coinsToGrant,
          params.purchaseTime,
          params.verificationMethod,
          idempotencyKey,
          nowIso,
          nowIso
        )
    );
  }

  if (isSubscription) {
    // Atomic BUY_MONTH upsert (EXTEND_FROM_ACTIVE_END policy):
    // - Genuine NEW transaction while ACTIVE extends from existing current_period_end + 30 UTC days.
    // - Otherwise starts at authoritative server UTC `nowIso` and ends at `nowIso + 30 UTC days`.
    // - Duplicate/restored transactions never reach here (blocked by UNIQUE constraint on wallet_purchases).
    statements.push(
      params.db
        .prepare(
          `INSERT INTO user_subscriptions (
             user_id, product_id, status, current_period_start, current_period_end, last_transaction_id, updated_at
           ) VALUES (?, 'BUY_MONTH', 'ACTIVE', ?, ?, ?, ?)
           ON CONFLICT(user_id) DO UPDATE SET
             status = 'ACTIVE',
             current_period_start = CASE
               WHEN user_subscriptions.status = 'ACTIVE' AND user_subscriptions.current_period_end > ?
               THEN user_subscriptions.current_period_start
               ELSE excluded.current_period_start
             END,
             current_period_end = CASE
               WHEN user_subscriptions.status = 'ACTIVE' AND user_subscriptions.current_period_end > ?
               THEN strftime('%Y-%m-%dT%H:%M:%fZ', user_subscriptions.current_period_end, '+30 days')
               ELSE excluded.current_period_end
             END,
             last_transaction_id = excluded.last_transaction_id,
             updated_at = excluded.updated_at`
        )
        .bind(params.userId, nowIso, freshEndIso, params.transactionId, nowIso, nowIso, nowIso)
    );
  } else {
    // Atomic coin credit + ledger insert in the same D1 batch.
    // Subquery for balance_after yields NULL (rolling back entire batch) if wallet row is missing.
    statements.push(
      params.db
        .prepare(
          `UPDATE wallets
           SET coin_balance = coin_balance + ?, updated_at = ?
           WHERE user_id = ?`
        )
        .bind(coinsToGrant, nowIso, params.userId),
      params.db
        .prepare(
          `INSERT INTO coin_ledger (
             user_id, transaction_type, amount, balance_after, reference_id, idempotency_key, metadata_json, created_at
           ) VALUES (
             ?, 'PURCHASE', ?,
             (SELECT coin_balance FROM wallets WHERE user_id = ?),
             ?, ?, ?, ?
           )`
        )
        .bind(
          params.userId,
          coinsToGrant,
          params.userId,
          params.transactionId,
          `ledger_purchase:${params.transactionId}`,
          JSON.stringify({ product_id: params.productId, verification_method: params.verificationMethod }),
          nowIso
        )
    );
  }

  try {
    const batchResults = await params.db.batch(statements);
    const offset = params.challengeHashToConsume ? 1 : 0;
    const purchaseChanges = batchResults[offset]?.meta?.changes ?? 0;
    if (purchaseChanges !== 1) {
      throw new Error("Atomic purchase batch did not persist purchase row.");
    }
    if (!isSubscription) {
      const walletChanges = batchResults[offset + 1]?.meta?.changes ?? 0;
      const ledgerChanges = batchResults[offset + 2]?.meta?.changes ?? 0;
      if (walletChanges !== 1 || ledgerChanges !== 1) {
        throw new Error("Atomic purchase batch failed to update wallet or ledger.");
      }
    }
  } catch (err) {
    // If a concurrent duplicate request committed the exact same purchase first, return idempotent / cross_account result.
    if (isUniqueConstraintError(err)) {
      const raced = await findWalletPurchase(params.db, params.transactionId, params.purchaseTokenHash);
      if (raced) {
        return await buildExistingPurchaseResult(params.db, raced, params.userId, now, nowIso);
      }
    }
    // If challenge guard rolled back the batch atomically (race on challenge reuse/expiry/mismatch).
    if (params.challengeHashToConsume && isNotNullConstraintError(err)) {
      const check = await params.db
        .prepare(
          `SELECT user_id, package_name, product_id, expires_at, used_at, bound_purchase_token_hash
           FROM wallet_challenges WHERE challenge_hash = ? LIMIT 1`
        )
        .bind(params.challengeHashToConsume)
        .first<{
          user_id: string | null;
          package_name: string;
          product_id: string;
          expires_at: string;
          used_at: string | null;
          bound_purchase_token_hash: string | null;
        }>();
      if (check) {
        if (check.used_at !== null) return { outcome: "invalid_challenge", reason: "reused" };
        if (check.user_id !== params.userId) return { outcome: "invalid_challenge", reason: "user_mismatch" };
        if (check.package_name !== params.packageName) return { outcome: "invalid_challenge", reason: "package_mismatch" };
        if (check.product_id !== params.productId) return { outcome: "invalid_challenge", reason: "product_mismatch" };
        if (check.bound_purchase_token_hash && check.bound_purchase_token_hash !== params.purchaseTokenHash) {
          return { outcome: "invalid_challenge", reason: "purchase_mismatch" };
        }
        if (check.expires_at <= nowIso) return { outcome: "invalid_challenge", reason: "expired" };
        return { outcome: "invalid_challenge", reason: "missing" };
      }
    }
    throw err;
  }

  const savedPurchase = await findWalletPurchase(params.db, params.transactionId, params.purchaseTokenHash);
  if (!savedPurchase) {
    throw new Error("Persisted wallet purchase could not be read back after commit.");
  }

  if (isSubscription) {
    const sub = await getEffectiveSubscriptionForUser(params.db, params.userId, now);
    return {
      outcome: "subscription_updated",
      purchase: savedPurchase,
      subscriptionStart: sub.start ?? nowIso,
      subscriptionEnd: sub.end ?? freshEndIso,
      alreadyProcessed: false,
    };
  }

  const updatedWallet = await getWalletForUser(params.db, params.userId);
  if (!updatedWallet) {
    throw new Error("Wallet missing after atomic purchase commit.");
  }
  return {
    outcome: "credited",
    purchase: savedPurchase,
    coinsGranted: coinsToGrant,
    coinBalance: updatedWallet.coin_balance,
    alreadyProcessed: false,
  };
}

async function buildExistingPurchaseResult(
  db: D1Database,
  existing: WalletPurchaseRow,
  requestingUserId: string,
  nowMs: number,
  nowIso: string
): Promise<
  | { outcome: "credited"; purchase: WalletPurchaseRow; coinsGranted: number; coinBalance: number; alreadyProcessed: boolean }
  | { outcome: "subscription_updated"; purchase: WalletPurchaseRow; subscriptionStart: string; subscriptionEnd: string; alreadyProcessed: boolean }
  | { outcome: "cross_account" }
  | { outcome: "revoked" }
> {
  if (existing.user_id !== requestingUserId) {
    return { outcome: "cross_account" };
  }
  if (existing.verification_status === "REVOKED") {
    return { outcome: "revoked" };
  }
  if (existing.product_id === MONTHLY_SUBSCRIPTION_PRODUCT_ID) {
    const sub = await getEffectiveSubscriptionForUser(db, requestingUserId, nowMs);
    return {
      outcome: "subscription_updated",
      purchase: existing,
      subscriptionStart: sub.start ?? nowIso,
      subscriptionEnd: sub.end ?? nowIso,
      alreadyProcessed: true,
    };
  }
  const wallet = await getWalletForUser(db, requestingUserId);
  return {
    outcome: "credited",
    purchase: existing,
    coinsGranted: existing.coins_granted,
    coinBalance: wallet?.coin_balance ?? 0,
    alreadyProcessed: true,
  };
}

/**
 * Automatically expires stale coin build reservations for a user and refunds their held coins atomically.
 *
 * Phase 10.2.1 wallet-first atomic D1 batch strategy:
 * 1. UPDATE wallets (+1 coin_balance, -1 reserved_balance) ONLY IF wallet row exists with
 *    `reserved_balance >= 1` AND the target reservation is still `RESERVED` and expired.
 * 2. INSERT BUILD_REFUND into coin_ledger (unique key `refund:{reservation_id}`) ONLY IF Step 1 changed 1 row.
 * 3. UPDATE build_reservations to 'EXPIRED' ONLY IF the refund ledger row actually exists AND the reservation
 *    is still `RESERVED` and expired.
 *
 * Guarantees:
 * - A reservation can NEVER be marked EXPIRED if the wallet row is missing or reserved_balance < 1.
 * - Any failure in Step 2 or Step 3 rolls back the entire SQLite batch atomically.
 * - Shared idempotency key `refund:{reservation_id}` blocks duplicate refunds even across expiry vs cancellation.
 * - If all 3 statements affect 0 rows while the reservation remains `RESERVED` and expired, throws loudly
 *   so the caller fails closed with 500 DATABASE_ERROR instead of silently dropping the refund.
 */
export async function expireStaleReservationsForUser(
  db: D1Database,
  userId: string,
  nowMs?: number
): Promise<number> {
  const nowIso = new Date(nowMs ?? Date.now()).toISOString();
  const staleRows = await db
    .prepare(
      `SELECT reservation_id, reserved_coins
       FROM build_reservations
       WHERE user_id = ? AND status = 'RESERVED' AND expires_at <= ?`
    )
    .bind(userId, nowIso)
    .all<{ reservation_id: string; reserved_coins: number }>();

  let expiredCount = 0;
  for (const row of staleRows.results ?? []) {
    if (row.reserved_coins === 1) {
      const refundLedgerKey = `refund:${row.reservation_id}`;
      const results = await db.batch([
        db
          .prepare(
            `UPDATE wallets
             SET coin_balance = coin_balance + 1,
                 reserved_balance = reserved_balance - 1,
                 updated_at = ?
             WHERE user_id = ?
               AND reserved_balance >= 1
               AND EXISTS (
                 SELECT 1 FROM build_reservations
                 WHERE reservation_id = ? AND user_id = ? AND status = 'RESERVED' AND expires_at <= ?
               )`
          )
          .bind(nowIso, userId, row.reservation_id, userId, nowIso),
        db
          .prepare(
            `INSERT INTO coin_ledger (
               user_id, transaction_type, amount, balance_after, reference_id, idempotency_key, metadata_json, created_at
             )
             SELECT ?, 'BUILD_REFUND', 1, coin_balance, ?, ?, ?, ?
             FROM wallets
             WHERE user_id = ? AND changes() = 1`
          )
          .bind(
            userId,
            row.reservation_id,
            refundLedgerKey,
            JSON.stringify({ reason: "reservation_expired" }),
            nowIso,
            userId
          ),
        db
          .prepare(
            `UPDATE build_reservations
             SET status = 'EXPIRED', updated_at = ?
             WHERE reservation_id = ?
               AND user_id = ?
               AND status = 'RESERVED'
               AND expires_at <= ?
               AND EXISTS (
                 SELECT 1 FROM coin_ledger WHERE idempotency_key = ?
               )`
          )
          .bind(nowIso, row.reservation_id, userId, nowIso, refundLedgerKey),
      ]);
      const cWallet = results[0]?.meta?.changes ?? 0;
      const cLedger = results[1]?.meta?.changes ?? 0;
      const cRes = results[2]?.meta?.changes ?? 0;
      if (cWallet === 1 && cLedger === 1 && cRes === 1) {
        expiredCount++;
      } else if (cWallet === 0 && cLedger === 0 && cRes === 0) {
        const reread = await getReservationForUser(db, userId, row.reservation_id);
        if (reread && reread.status === "RESERVED" && reread.expires_at <= nowIso) {
          throw new Error("Wallet missing or reserved_balance inconsistent during reservation expiry refund.");
        }
      } else {
        throw new Error("Atomic reservation expiry batch affected an unexpected number of rows.");
      }
    } else {
      const upd = await db
        .prepare(
          `UPDATE build_reservations
           SET status = 'EXPIRED', updated_at = ?
           WHERE reservation_id = ? AND user_id = ? AND status = 'RESERVED' AND expires_at <= ?`
        )
        .bind(nowIso, row.reservation_id, userId, nowIso)
        .run();
      if ((upd.meta?.changes ?? 0) === 1) {
        expiredCount++;
      }
    }
  }
  return expiredCount;
}

export async function reserveBuildAtomically(params: {
  db: D1Database;
  userId: string;
  idempotencyKey: string;
  ttlSeconds: number;
  nowMs?: number;
}): Promise<
  | { outcome: "reserved"; reservation: BuildReservationRow; coinBalance: number; reservedBalance: number; alreadyExisted: boolean }
  | { outcome: "insufficient_coins"; coinBalance: number; reservedBalance: number }
> {
  const now = params.nowMs ?? Date.now();
  const nowIso = new Date(now).toISOString();
  const expiresIso = new Date(now + params.ttlSeconds * 1000).toISOString();

  await expireStaleReservationsForUser(params.db, params.userId, now);

  // Fast-path idempotency check so retries never reserve a second coin.
  const existing = await findReservationByIdempotencyKey(params.db, params.userId, params.idempotencyKey);
  if (existing) {
    const wallet = await getWalletForUser(params.db, params.userId);
    return {
      outcome: "reserved",
      reservation: existing,
      coinBalance: wallet?.coin_balance ?? 0,
      reservedBalance: wallet?.reserved_balance ?? 0,
      alreadyExisted: true,
    };
  }

  const reservationId = generateOpaqueId("res", 12);
  const sub = await getEffectiveSubscriptionForUser(params.db, params.userId, now);
  if (sub.unlimitedBuilds) {
    try {
      await params.db
        .prepare(
          `INSERT INTO build_reservations (
             reservation_id, user_id, authorization_type, reserved_coins, status,
             idempotency_key, expires_at, created_at, updated_at
           ) VALUES (?, ?, 'SUBSCRIPTION', 0, 'RESERVED', ?, ?, ?, ?)`
        )
        .bind(reservationId, params.userId, params.idempotencyKey, expiresIso, nowIso, nowIso)
        .run();
    } catch (err) {
      if (isUniqueConstraintError(err)) {
        const raced = await findReservationByIdempotencyKey(params.db, params.userId, params.idempotencyKey);
        if (raced) {
          const wallet = await getWalletForUser(params.db, params.userId);
          return {
            outcome: "reserved",
            reservation: raced,
            coinBalance: wallet?.coin_balance ?? 0,
            reservedBalance: wallet?.reserved_balance ?? 0,
            alreadyExisted: true,
          };
        }
      }
      throw err;
    }

    const reservation = await getReservationForUser(params.db, params.userId, reservationId);
    const wallet = await getWalletForUser(params.db, params.userId);
    return {
      outcome: "reserved",
      reservation: reservation!,
      coinBalance: wallet?.coin_balance ?? 0,
      reservedBalance: wallet?.reserved_balance ?? 0,
      alreadyExisted: false,
    };
  }

  // Single atomic D1 batch:
  // 1. Insert build_reservations (UNIQUE idempotency_key prevents duplicate reservation).
  // 2. Decrement coin_balance & increment reserved_balance (CHECK coin_balance >= 0 rolls back entire batch if 0 coins).
  // 3. Insert coin_ledger using post-debit balance (NOT NULL rolls back entire batch if wallet row missing).
  try {
    const batchResults = await params.db.batch([
      params.db
        .prepare(
          `INSERT INTO build_reservations (
             reservation_id, user_id, authorization_type, reserved_coins, status,
             idempotency_key, expires_at, created_at, updated_at
           ) VALUES (?, ?, 'COIN', 1, 'RESERVED', ?, ?, ?, ?)`
        )
        .bind(reservationId, params.userId, params.idempotencyKey, expiresIso, nowIso, nowIso),
      params.db
        .prepare(
          `UPDATE wallets
           SET coin_balance = coin_balance - 1,
               reserved_balance = reserved_balance + 1,
               updated_at = ?
           WHERE user_id = ?`
        )
        .bind(nowIso, params.userId),
      params.db
        .prepare(
          `INSERT INTO coin_ledger (
             user_id, transaction_type, amount, balance_after, reference_id, idempotency_key, metadata_json, created_at
           ) VALUES (
             ?, 'BUILD_RESERVATION', -1,
             (SELECT coin_balance FROM wallets WHERE user_id = ?),
             ?, ?, ?, ?
           )`
        )
        .bind(
          params.userId,
          params.userId,
          reservationId,
          `reserve:${reservationId}`,
          JSON.stringify({ authorization_type: "COIN" }),
          nowIso
        ),
    ]);
    if (
      (batchResults[0]?.meta?.changes ?? 0) !== 1 ||
      (batchResults[1]?.meta?.changes ?? 0) !== 1 ||
      (batchResults[2]?.meta?.changes ?? 0) !== 1
    ) {
      throw new Error("Atomic build reservation batch failed.");
    }
  } catch (err) {
    if (isCheckConstraintError(err)) {
      const wallet = await getWalletForUser(params.db, params.userId);
      return {
        outcome: "insufficient_coins",
        coinBalance: wallet?.coin_balance ?? 0,
        reservedBalance: wallet?.reserved_balance ?? 0,
      };
    }
    if (isUniqueConstraintError(err)) {
      const raced = await findReservationByIdempotencyKey(params.db, params.userId, params.idempotencyKey);
      if (raced) {
        const wallet = await getWalletForUser(params.db, params.userId);
        return {
          outcome: "reserved",
          reservation: raced,
          coinBalance: wallet?.coin_balance ?? 0,
          reservedBalance: wallet?.reserved_balance ?? 0,
          alreadyExisted: true,
        };
      }
    }
    throw err;
  }

  const updatedWallet = await getWalletForUser(params.db, params.userId);
  const reservation = await getReservationForUser(params.db, params.userId, reservationId);
  return {
    outcome: "reserved",
    reservation: reservation!,
    coinBalance: updatedWallet?.coin_balance ?? 0,
    reservedBalance: updatedWallet?.reserved_balance ?? 0,
    alreadyExisted: false,
  };
}

async function findReservationByIdempotencyKey(
  db: D1Database,
  userId: string,
  idempotencyKey: string
): Promise<BuildReservationRow | null> {
  return await db
    .prepare(
      `SELECT reservation_id, user_id, authorization_type, reserved_coins, status,
              idempotency_key, complete_idempotency_key, cancel_idempotency_key,
              expires_at, created_at, completed_at, cancelled_at, updated_at
       FROM build_reservations
       WHERE idempotency_key = ? AND user_id = ?
       LIMIT 1`
    )
    .bind(idempotencyKey, userId)
    .first<BuildReservationRow>();
}

export async function getReservationForUser(
  db: D1Database,
  userId: string,
  reservationId: string
): Promise<BuildReservationRow | null> {
  return await db
    .prepare(
      `SELECT reservation_id, user_id, authorization_type, reserved_coins, status,
              idempotency_key, complete_idempotency_key, cancel_idempotency_key,
              expires_at, created_at, completed_at, cancelled_at, updated_at
       FROM build_reservations
       WHERE reservation_id = ? AND user_id = ?
       LIMIT 1`
    )
    .bind(reservationId, userId)
    .first<BuildReservationRow>();
}

export async function completeBuildReservation(params: {
  db: D1Database;
  userId: string;
  reservationId: string;
  idempotencyKey: string;
  nowMs?: number;
}): Promise<
  | { outcome: "completed"; reservation: BuildReservationRow; coinBalance: number; reservedBalance: number; alreadyCompleted: boolean }
  | { outcome: "not_found" }
  | { outcome: "conflict"; status: string }
  | { outcome: "expired" }
> {
  const now = params.nowMs ?? Date.now();
  const nowIso = new Date(now).toISOString();

  const existing = await getReservationForUser(params.db, params.userId, params.reservationId);
  if (!existing) return { outcome: "not_found" };

  if (existing.status === "COMPLETED") {
    const wallet = await getWalletForUser(params.db, params.userId);
    return {
      outcome: "completed",
      reservation: existing,
      coinBalance: wallet?.coin_balance ?? 0,
      reservedBalance: wallet?.reserved_balance ?? 0,
      alreadyCompleted: true,
    };
  }
  if (existing.status === "CANCELLED" || existing.status === "EXPIRED") {
    return { outcome: existing.status === "EXPIRED" ? "expired" : "conflict", status: existing.status };
  }
  if (existing.expires_at <= nowIso) {
    await expireStaleReservationsForUser(params.db, params.userId, now);
    return { outcome: "expired" };
  }

  let changed = false;
  try {
    if (existing.reserved_coins === 1) {
      // Wallet-first atomic D1 batch:
      // 1. Decrement reserved_balance ONLY IF wallet exists with reserved_balance >= 1 AND reservation is RESERVED & unexpired.
      // 2. Mark reservation COMPLETED ONLY IF Step 1 updated exactly 1 row (`changes() = 1`).
      const results = await params.db.batch([
        params.db
          .prepare(
            `UPDATE wallets
             SET reserved_balance = reserved_balance - 1,
                 updated_at = ?
             WHERE user_id = ?
               AND reserved_balance >= 1
               AND EXISTS (
                 SELECT 1 FROM build_reservations
                 WHERE reservation_id = ? AND user_id = ? AND status = 'RESERVED' AND expires_at > ?
               )`
          )
          .bind(nowIso, params.userId, params.reservationId, params.userId, nowIso),
        params.db
          .prepare(
            `UPDATE build_reservations
             SET status = 'COMPLETED',
                 completed_at = ?,
                 complete_idempotency_key = ?,
                 updated_at = ?
             WHERE reservation_id = ?
               AND user_id = ?
               AND status = 'RESERVED'
               AND expires_at > ?
               AND changes() = 1`
          )
          .bind(nowIso, params.idempotencyKey, nowIso, params.reservationId, params.userId, nowIso),
      ]);
      const cWallet = results[0]?.meta?.changes ?? 0;
      const cRes = results[1]?.meta?.changes ?? 0;
      if (cWallet === 1 && cRes === 1) {
        changed = true;
      } else if (cWallet === 0 && cRes === 0) {
        changed = false;
      } else {
        throw new Error("Atomic build completion batch affected an unexpected number of rows.");
      }
    } else {
      const upd = await params.db
        .prepare(
          `UPDATE build_reservations
           SET status = 'COMPLETED',
               completed_at = ?,
               complete_idempotency_key = ?,
               updated_at = ?
           WHERE reservation_id = ? AND user_id = ? AND status = 'RESERVED' AND expires_at > ?`
        )
        .bind(nowIso, params.idempotencyKey, nowIso, params.reservationId, params.userId, nowIso)
        .run();
      changed = (upd.meta?.changes ?? 0) === 1;
    }
  } catch (err) {
    if (!isUniqueConstraintError(err)) throw err;
    changed = false;
  }

  if (!changed) {
    const reread = await getReservationForUser(params.db, params.userId, params.reservationId);
    if (reread?.status === "COMPLETED") {
      const wallet = await getWalletForUser(params.db, params.userId);
      return {
        outcome: "completed",
        reservation: reread,
        coinBalance: wallet?.coin_balance ?? 0,
        reservedBalance: wallet?.reserved_balance ?? 0,
        alreadyCompleted: true,
      };
    }
    if (reread && reread.status === "RESERVED" && reread.expires_at <= nowIso) {
      await expireStaleReservationsForUser(params.db, params.userId, now);
      return { outcome: "expired" };
    }
    if (reread?.status === "EXPIRED") {
      return { outcome: "expired" };
    }
    if (reread && reread.status === "RESERVED" && reread.reserved_coins === 1) {
      // Wallet row is missing or reserved_balance was < 1 while reservation remained RESERVED & unexpired.
      throw new Error("Wallet missing or reserved_balance inconsistent during build completion.");
    }
    return { outcome: "conflict", status: reread?.status ?? "UNKNOWN" };
  }

  const wallet = await getWalletForUser(params.db, params.userId);
  const done = await getReservationForUser(params.db, params.userId, params.reservationId);
  return {
    outcome: "completed",
    reservation: done!,
    coinBalance: wallet?.coin_balance ?? 0,
    reservedBalance: wallet?.reserved_balance ?? 0,
    alreadyCompleted: false,
  };
}

export async function cancelBuildReservation(params: {
  db: D1Database;
  userId: string;
  reservationId: string;
  idempotencyKey: string;
  nowMs?: number;
}): Promise<
  | { outcome: "cancelled"; reservation: BuildReservationRow; coinBalance: number; reservedBalance: number; refunded: boolean; alreadyCancelled: boolean }
  | { outcome: "not_found" }
  | { outcome: "conflict"; status: string }
> {
  const now = params.nowMs ?? Date.now();
  const nowIso = new Date(now).toISOString();

  const existing = await getReservationForUser(params.db, params.userId, params.reservationId);
  if (!existing) return { outcome: "not_found" };

  if (existing.status === "CANCELLED" || existing.status === "EXPIRED") {
    const wallet = await getWalletForUser(params.db, params.userId);
    return {
      outcome: "cancelled",
      reservation: existing,
      coinBalance: wallet?.coin_balance ?? 0,
      reservedBalance: wallet?.reserved_balance ?? 0,
      refunded: false,
      alreadyCancelled: true,
    };
  }
  if (existing.status === "COMPLETED") {
    return { outcome: "conflict", status: "COMPLETED" };
  }

  let changed = false;
  let refunded = false;
  try {
    if (existing.reserved_coins === 1) {
      // Phase 10.2.1 wallet-first atomic D1 batch:
      // 1. Refund wallet (+1 coin_balance, -1 reserved_balance) ONLY IF wallet exists with reserved_balance >= 1
      //    AND reservation is still in RESERVED state.
      // 2. Insert BUILD_REFUND ledger entry (shared unique key `refund:{reservation_id}`) ONLY IF Step 1 updated 1 row.
      // 3. Mark reservation CANCELLED ONLY IF the refund ledger row actually exists in the same transaction.
      // Prevents marking CANCELLED when wallet row is missing or reserved_balance has drifted.
      const refundLedgerKey = `refund:${params.reservationId}`;
      const results = await params.db.batch([
        params.db
          .prepare(
            `UPDATE wallets
             SET coin_balance = coin_balance + 1,
                 reserved_balance = reserved_balance - 1,
                 updated_at = ?
             WHERE user_id = ?
               AND reserved_balance >= 1
               AND EXISTS (
                 SELECT 1 FROM build_reservations
                 WHERE reservation_id = ? AND user_id = ? AND status = 'RESERVED'
               )`
          )
          .bind(nowIso, params.userId, params.reservationId, params.userId),
        params.db
          .prepare(
            `INSERT INTO coin_ledger (
               user_id, transaction_type, amount, balance_after, reference_id, idempotency_key, metadata_json, created_at
             )
             SELECT ?, 'BUILD_REFUND', 1, coin_balance, ?, ?, ?, ?
             FROM wallets
             WHERE user_id = ? AND changes() = 1`
          )
          .bind(
            params.userId,
            params.reservationId,
            refundLedgerKey,
            JSON.stringify({ reason: "build_cancelled_or_failed" }),
            nowIso,
            params.userId
          ),
        params.db
          .prepare(
            `UPDATE build_reservations
             SET status = 'CANCELLED',
                 cancelled_at = ?,
                 cancel_idempotency_key = ?,
                 updated_at = ?
             WHERE reservation_id = ?
               AND user_id = ?
               AND status = 'RESERVED'
               AND EXISTS (
                 SELECT 1 FROM coin_ledger WHERE idempotency_key = ?
               )`
          )
          .bind(nowIso, params.idempotencyKey, nowIso, params.reservationId, params.userId, refundLedgerKey),
      ]);
      const cWallet = results[0]?.meta?.changes ?? 0;
      const cLedger = results[1]?.meta?.changes ?? 0;
      const cRes = results[2]?.meta?.changes ?? 0;
      if (cWallet === 1 && cLedger === 1 && cRes === 1) {
        changed = true;
        refunded = true;
      } else if (cWallet === 0 && cLedger === 0 && cRes === 0) {
        changed = false;
        refunded = false;
      } else {
        throw new Error("Atomic build cancellation batch affected an unexpected number of rows.");
      }
    } else {
      const upd = await params.db
        .prepare(
          `UPDATE build_reservations
           SET status = 'CANCELLED',
               cancelled_at = ?,
               cancel_idempotency_key = ?,
               updated_at = ?
           WHERE reservation_id = ? AND user_id = ? AND status = 'RESERVED'`
        )
        .bind(nowIso, params.idempotencyKey, nowIso, params.reservationId, params.userId)
        .run();
      changed = (upd.meta?.changes ?? 0) === 1;
    }
  } catch (err) {
    if (!isUniqueConstraintError(err)) throw err;
    changed = false;
  }

  if (!changed) {
    const reread = await getReservationForUser(params.db, params.userId, params.reservationId);
    if (reread?.status === "CANCELLED" || reread?.status === "EXPIRED") {
      const wallet = await getWalletForUser(params.db, params.userId);
      return {
        outcome: "cancelled",
        reservation: reread,
        coinBalance: wallet?.coin_balance ?? 0,
        reservedBalance: wallet?.reserved_balance ?? 0,
        refunded: false,
        alreadyCancelled: true,
      };
    }
    if (reread && reread.status === "RESERVED" && reread.reserved_coins === 1) {
      throw new Error("Wallet missing or reserved_balance inconsistent during build cancellation refund.");
    }
    return { outcome: "conflict", status: reread?.status ?? "UNKNOWN" };
  }

  const wallet = await getWalletForUser(params.db, params.userId);
  const done = await getReservationForUser(params.db, params.userId, params.reservationId);
  return {
    outcome: "cancelled",
    reservation: done!,
    coinBalance: wallet?.coin_balance ?? 0,
    reservedBalance: wallet?.reserved_balance ?? 0,
    refunded,
    alreadyCancelled: false,
  };
}

export async function createWalletChallenge(params: {
  db: D1Database;
  challengeRaw: string;
  userId: string;
  packageName: string;
  productId: BarnamehSazWalletProductId;
  ttlSeconds: number;
  boundPurchaseTokenHash?: string | null;
  nowMs?: number;
}): Promise<{ expiresAt: string }> {
  const now = params.nowMs ?? Date.now();
  const createdAt = new Date(now).toISOString();
  const expiresAt = new Date(now + params.ttlSeconds * 1000).toISOString();
  const hash = await (await import("./crypto.ts")).sha256Hex(params.challengeRaw);

  await params.db
    .prepare(
      `INSERT INTO wallet_challenges (
         challenge_hash, user_id, package_name, product_id, expires_at, used_at, created_at, bound_purchase_token_hash
       ) VALUES (?, ?, ?, ?, ?, NULL, ?, ?)`
    )
    .bind(
      hash,
      params.userId,
      params.packageName,
      params.productId,
      expiresAt,
      createdAt,
      params.boundPurchaseTokenHash ?? null
    )
    .run();
  return { expiresAt };
}

/**
 * Atomically issues a fresh purchase-bound recovery challenge for a paid Myket purchase whose
 * original server-issued `developerPayload` challenge expired while offline.
 *
 * Security invariants:
 * - Original challenge MUST exist in `wallet_challenges` and match exact (user_id, product_id, package_name).
 * - If original challenge is unused & expired -> atomically marks original used and inserts new recovery
 *   challenge bound to `bound_purchase_token_hash`.
 * - If original challenge was already rotated by a previous interrupted recovery attempt for THIS exact
 *   uncommitted `purchase_token_hash` -> atomically rotates that unused recovery row to a fresh one.
 * - Rejects any cross-account, wrong-SKU, wrong-package, missing, or already-consumed challenge.
 */
export async function issueRecoveryChallengeAtomically(params: {
  db: D1Database;
  originalChallengeRaw: string;
  newChallengeRaw: string;
  userId: string;
  packageName: string;
  productId: BarnamehSazWalletProductId;
  purchaseTokenHash: string;
  ttlSeconds: number;
  nowMs?: number;
}): Promise<
  | { outcome: "issued"; expiresAt: string }
  | { outcome: "not_expired"; expiresAt: string }
  | { outcome: "unverifiable" }
  | { outcome: "invalid"; reason: ChallengeValidationStatus }
> {
  const raw = params.originalChallengeRaw.trim();
  if (!raw.startsWith("bsz_ch_")) {
    return { outcome: "unverifiable" };
  }

  const now = params.nowMs ?? Date.now();
  const nowIso = new Date(now).toISOString();
  const newExpiresAt = new Date(now + params.ttlSeconds * 1000).toISOString();
  const { sha256Hex } = await import("./crypto.ts");
  const origHash = await sha256Hex(raw);
  const newHash = await sha256Hex(params.newChallengeRaw);

  const orig = await params.db
    .prepare(
      `SELECT challenge_hash, user_id, package_name, product_id, expires_at, used_at, bound_purchase_token_hash
       FROM wallet_challenges
       WHERE challenge_hash = ?
       LIMIT 1`
    )
    .bind(origHash)
    .first<{
      challenge_hash: string;
      user_id: string | null;
      package_name: string;
      product_id: string;
      expires_at: string;
      used_at: string | null;
      bound_purchase_token_hash: string | null;
    }>();

  if (!orig) return { outcome: "unverifiable" };
  if (orig.user_id !== params.userId) return { outcome: "invalid", reason: "user_mismatch" };
  if (orig.package_name !== params.packageName) return { outcome: "invalid", reason: "package_mismatch" };
  if (orig.product_id !== params.productId) return { outcome: "invalid", reason: "product_mismatch" };
  if (orig.bound_purchase_token_hash && orig.bound_purchase_token_hash !== params.purchaseTokenHash) {
    return { outcome: "invalid", reason: "purchase_mismatch" };
  }

  if (orig.used_at === null) {
    if (orig.expires_at > nowIso) {
      return { outcome: "not_expired", expiresAt: orig.expires_at };
    }
    // Atomically mark expired original challenge used and insert a fresh purchase-bound recovery challenge.
    const batchRes = await params.db.batch([
      params.db
        .prepare(
          `UPDATE wallet_challenges
           SET used_at = ?
           WHERE challenge_hash = ?
             AND user_id = ?
             AND product_id = ?
             AND package_name = ?
             AND used_at IS NULL
             AND expires_at <= ?`
        )
        .bind(nowIso, origHash, params.userId, params.productId, params.packageName, nowIso),
      params.db
        .prepare(
          `INSERT INTO wallet_challenges (
             challenge_hash, user_id, package_name, product_id, expires_at, used_at, created_at, bound_purchase_token_hash
           )
           SELECT ?, ?, ?, ?, ?, NULL, ?, ?
           WHERE changes() = 1`
        )
        .bind(
          newHash,
          params.userId,
          params.packageName,
          params.productId,
          newExpiresAt,
          nowIso,
          params.purchaseTokenHash
        ),
    ]);
    if ((batchRes[0]?.meta?.changes ?? 0) === 1 && (batchRes[1]?.meta?.changes ?? 0) === 1) {
      return { outcome: "issued", expiresAt: newExpiresAt };
    }
    return { outcome: "invalid", reason: "reused" };
  }

  // Original expired challenge was already marked used. Allow safe rotation ONLY if there is an existing
  // UNUSED recovery challenge bound strictly to this exact (user, product, package, purchaseTokenHash).
  const pendingRec = await params.db
    .prepare(
      `SELECT challenge_hash
       FROM wallet_challenges
       WHERE user_id = ?
         AND product_id = ?
         AND package_name = ?
         AND bound_purchase_token_hash = ?
         AND used_at IS NULL
       ORDER BY id DESC
       LIMIT 1`
    )
    .bind(params.userId, params.productId, params.packageName, params.purchaseTokenHash)
    .first<{ challenge_hash: string }>();

  if (!pendingRec) {
    return { outcome: "invalid", reason: "reused" };
  }

  const rotateRes = await params.db.batch([
    params.db
      .prepare(
        `UPDATE wallet_challenges
         SET used_at = ?
         WHERE challenge_hash = ?
           AND user_id = ?
           AND product_id = ?
           AND package_name = ?
           AND bound_purchase_token_hash = ?
           AND used_at IS NULL`
      )
      .bind(
        nowIso,
        pendingRec.challenge_hash,
        params.userId,
        params.productId,
        params.packageName,
        params.purchaseTokenHash
      ),
    params.db
      .prepare(
        `INSERT INTO wallet_challenges (
           challenge_hash, user_id, package_name, product_id, expires_at, used_at, created_at, bound_purchase_token_hash
         )
         SELECT ?, ?, ?, ?, ?, NULL, ?, ?
         WHERE changes() = 1`
      )
      .bind(
        newHash,
        params.userId,
        params.packageName,
        params.productId,
        newExpiresAt,
        nowIso,
        params.purchaseTokenHash
      ),
  ]);

  if ((rotateRes[0]?.meta?.changes ?? 0) === 1 && (rotateRes[1]?.meta?.changes ?? 0) === 1) {
    return { outcome: "issued", expiresAt: newExpiresAt };
  }
  return { outcome: "invalid", reason: "reused" };
}

export async function consumeWalletChallengeIfIssued(params: {
  db: D1Database;
  challengeRaw?: string;
  userId: string;
  productId: BarnamehSazWalletProductId;
  packageName: string;
  nowMs?: number;
}): Promise<"consumed" | "invalid" | "not_server_challenge"> {
  const raw = params.challengeRaw?.trim() ?? "";
  if (!raw.startsWith("bsz_ch_")) {
    return "not_server_challenge";
  }
  const nowIso = new Date(params.nowMs ?? Date.now()).toISOString();
  const hash = await (await import("./crypto.ts")).sha256Hex(raw);

  const upd = await params.db
    .prepare(
      `UPDATE wallet_challenges
       SET used_at = ?
       WHERE challenge_hash = ?
         AND user_id = ?
         AND product_id = ?
         AND package_name = ?
         AND used_at IS NULL
         AND expires_at > ?`
    )
    .bind(nowIso, hash, params.userId, params.productId, params.packageName, nowIso)
    .run();

  return (upd.meta?.changes ?? 0) === 1 ? "consumed" : "invalid";
}

export async function listUserSubscriptionPurchases(
  db: D1Database,
  userId: string
): Promise<WalletPurchaseRow[]> {
  const rows = await db
    .prepare(
      `SELECT id, transaction_id, purchase_token_hash, user_id, product_id, item_type,
              package_name, coins_granted, purchase_state, purchase_time,
              verification_method, verification_status, idempotency_key, created_at, updated_at
       FROM wallet_purchases
       WHERE user_id = ? AND product_id = 'BUY_MONTH'
       ORDER BY purchase_time DESC
       LIMIT 10`
    )
    .bind(userId)
    .all<WalletPurchaseRow>();
  return rows.results ?? [];
}
