import { sha256Hex } from "./crypto.ts";
import type { D1Database, PurchaseTransactionRow, VipEntitlementRow } from "./types.ts";

export interface UpsertVerifiedPurchaseResult {
  entitlement: VipEntitlementRow;
  transaction: PurchaseTransactionRow;
  createdNew: boolean;
}

/**
 * Derives a deterministic, privacy-safe transaction identifier.
 * Uses a SHA-256 hash of `orderId` (when provided by Myket) or `purchaseToken`
 * so raw tokens are NEVER stored in D1.
 */
export async function computeTransactionIdentifiers(params: {
  packageName: string;
  productId: string;
  orderId: string;
  purchaseToken: string;
}): Promise<{ transactionId: string; purchaseTokenHash: string }> {
  const purchaseTokenHash = await sha256Hex(
    `token|${params.packageName}|${params.productId}|${params.purchaseToken}`
  );
  const stableSeed = params.orderId.trim()
    ? `order|${params.packageName}|${params.productId}|${params.orderId.trim()}`
    : `token_fallback|${purchaseTokenHash}`;
  const transactionId = `tx_${await sha256Hex(stableSeed)}`;
  return { transactionId, purchaseTokenHash };
}

export async function findExistingTransaction(
  db: D1Database,
  transactionId: string,
  purchaseTokenHash: string
): Promise<PurchaseTransactionRow | null> {
  return await db
    .prepare(
      `SELECT id, transaction_id, purchase_token_hash, product_id, package_name,
              purchase_state, purchase_time, verification_method, verification_status,
              created_at, updated_at
       FROM purchase_transactions
       WHERE transaction_id = ? OR purchase_token_hash = ?
       LIMIT 1`
    )
    .bind(transactionId, purchaseTokenHash)
    .first<PurchaseTransactionRow>();
}

export async function findEntitlementByTransactionId(
  db: D1Database,
  transactionId: string
): Promise<VipEntitlementRow | null> {
  return await db
    .prepare(
      `SELECT id, entitlement_id, transaction_id, product_id, package_name,
              status, issued_at, created_at, updated_at
       FROM vip_entitlements
       WHERE transaction_id = ?
       LIMIT 1`
    )
    .bind(transactionId)
    .first<VipEntitlementRow>();
}

export async function findEntitlementById(
  db: D1Database,
  entitlementId: string
): Promise<VipEntitlementRow | null> {
  return await db
    .prepare(
      `SELECT id, entitlement_id, transaction_id, product_id, package_name,
              status, issued_at, created_at, updated_at
       FROM vip_entitlements
       WHERE entitlement_id = ?
       LIMIT 1`
    )
    .bind(entitlementId)
    .first<VipEntitlementRow>();
}

/**
 * Idempotent persistence for a verified Myket purchase and its permanent VIP entitlement.
 * Uniqueness constraints guarantee repeated or concurrent requests for the same transaction
 * return the SAME single entitlement record without creating duplicates.
 */
export async function upsertVerifiedPurchaseAndEntitlement(params: {
  db: D1Database;
  transactionId: string;
  purchaseTokenHash: string;
  productId: string;
  packageName: string;
  purchaseState: number;
  purchaseTime: number;
  verificationMethod: "rsa_signature" | "rsa_and_myket_api";
  nowIso: string;
}): Promise<UpsertVerifiedPurchaseResult> {
  const existingTx = await findExistingTransaction(
    params.db,
    params.transactionId,
    params.purchaseTokenHash
  );

  if (existingTx) {
    const existingEnt = await findEntitlementByTransactionId(params.db, existingTx.transaction_id);
    if (existingEnt) {
      // Upgrade verification_method record if Myket S2S API just confirmed an earlier RSA-only record.
      if (
        existingTx.verification_method === "rsa_signature" &&
        params.verificationMethod === "rsa_and_myket_api"
      ) {
        await params.db
          .prepare(
            `UPDATE purchase_transactions
             SET verification_method = ?, updated_at = ?
             WHERE id = ?`
          )
          .bind(params.verificationMethod, params.nowIso, existingTx.id)
          .run();
      }
      return { transaction: existingTx, entitlement: existingEnt, createdNew: false };
    }
  }

  const newEntitlementId = `ent_${crypto.randomUUID().replace(/-/g, "")}`;

  // Insert transaction and entitlement atomically via D1 batch with OR IGNORE on UNIQUE keys.
  await params.db.batch([
    params.db
      .prepare(
        `INSERT OR IGNORE INTO purchase_transactions (
           transaction_id, purchase_token_hash, product_id, package_name,
           purchase_state, purchase_time, verification_method, verification_status,
           created_at, updated_at
         ) VALUES (?, ?, ?, ?, ?, ?, ?, 'VERIFIED', ?, ?)`
      )
      .bind(
        params.transactionId,
        params.purchaseTokenHash,
        params.productId,
        params.packageName,
        params.purchaseState,
        params.purchaseTime,
        params.verificationMethod,
        params.nowIso,
        params.nowIso
      ),
    params.db
      .prepare(
        `INSERT OR IGNORE INTO vip_entitlements (
           entitlement_id, transaction_id, product_id, package_name,
           status, issued_at, created_at, updated_at
         ) VALUES (?, ?, ?, ?, 'ACTIVE', ?, ?, ?)`
      )
      .bind(
        newEntitlementId,
        params.transactionId,
        params.productId,
        params.packageName,
        params.nowIso,
        params.nowIso,
        params.nowIso
      ),
  ]);

  const tx = await findExistingTransaction(
    params.db,
    params.transactionId,
    params.purchaseTokenHash
  );
  if (!tx) {
    throw new Error("Transaction persistence failed");
  }
  const ent = await findEntitlementByTransactionId(params.db, tx.transaction_id);
  if (!ent) {
    throw new Error("Entitlement persistence failed");
  }

  return {
    transaction: tx,
    entitlement: ent,
    createdNew: ent.entitlement_id === newEntitlementId,
  };
}

export async function createChallengeRecord(params: {
  db: D1Database;
  challengeRaw: string;
  packageName: string;
  productId: string;
  ttlSeconds: number;
  nowMs?: number;
}): Promise<{ expiresAt: string }> {
  const now = params.nowMs ?? Date.now();
  const createdAt = new Date(now).toISOString();
  const expiresAt = new Date(now + params.ttlSeconds * 1000).toISOString();
  const hash = await sha256Hex(params.challengeRaw);

  await params.db
    .prepare(
      `INSERT INTO verification_challenges (challenge_hash, package_name, product_id, expires_at, used_at, created_at)
       VALUES (?, ?, ?, ?, NULL, ?)`
    )
    .bind(hash, params.packageName, params.productId, expiresAt, createdAt)
    .run();

  return { expiresAt };
}

/**
 * Consumes a single-use challenge if present and valid.
 * Returns:
 * - "consumed" if it existed, wasn't expired, and wasn't used before
 * - "invalid" if it looks like a server challenge prefix (`bsz_ch_`) but is missing, expired, or reused
 * - "not_server_challenge" if it is a legacy/local nonce (e.g. from offline-initiated checkout or restore)
 */
export async function consumeChallengeIfServerIssued(params: {
  db: D1Database;
  challengeRaw?: string;
  nowMs?: number;
}): Promise<"consumed" | "invalid" | "not_server_challenge"> {
  const raw = params.challengeRaw?.trim() ?? "";
  if (!raw.startsWith("bsz_ch_")) {
    return "not_server_challenge";
  }
  const nowIso = new Date(params.nowMs ?? Date.now()).toISOString();
  const hash = await sha256Hex(raw);

  const row = await params.db
    .prepare(
      `SELECT id, expires_at, used_at
       FROM verification_challenges
       WHERE challenge_hash = ?
       LIMIT 1`
    )
    .bind(hash)
    .first<{ id: number; expires_at: string; used_at: string | null }>();

  if (!row || row.used_at !== null || row.expires_at < nowIso) {
    return "invalid";
  }

  const updateRes = await params.db
    .prepare(
      `UPDATE verification_challenges
       SET used_at = ?
       WHERE id = ? AND used_at IS NULL`
    )
    .bind(nowIso, row.id)
    .run();

  if ((updateRes.meta?.changes ?? 0) === 0) {
    return "invalid";
  }
  return "consumed";
}
