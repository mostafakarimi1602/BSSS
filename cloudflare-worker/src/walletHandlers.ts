import { randomHex, verifyMyketRsaSignature } from "./crypto.ts";
import { computeTransactionIdentifiers } from "./db.ts";
import { verifyPurchaseWithMyketApi } from "./myketApi.ts";
import { checkRateLimit } from "./rateLimit.ts";
import {
  computeRecoveryLookupHash,
  generateRecoveryCode,
  hashRecoveryCode,
  signBuildAuthorization,
  verifyRecoveryCodeHash,
} from "./security.ts";
import { EXPECTED_PACKAGE_NAME, type Env } from "./types.ts";
import {
  applyVerifiedWalletPurchase,
  authenticateBearerToken,
  cancelBuildReservation,
  completeBuildReservation,
  createAnonymousAccount,
  createWalletChallenge,
  expireStaleReservationsForUser,
  findUserByRecoveryLookup,
  findWalletPurchase,
  getEffectiveSubscriptionForUser,
  getWalletForUser,
  inspectWalletChallenge,
  issueRecoveryChallengeAtomically,
  listLedgerForUser,
  listUserSubscriptionPurchases,
  reserveBuildAtomically,
  rotateSessionOnRecovery,
  type AuthenticatedContext,
  type ChallengeValidationStatus,
} from "./walletDb.ts";
import {
  ALL_WALLET_PRODUCT_IDS,
  BUILD_RESERVATION_TTL_SECONDS,
  DEFAULT_SESSION_TTL_DAYS,
  INITIAL_FREE_COINS,
  MONTHLY_SUBSCRIPTION_STACKING_POLICY,
  coinAmountForProduct,
  type WalletErrorCode,
} from "./walletTypes.ts";
import {
  readBoundedWalletJson,
  validateBuildFinalizeRequest,
  validateBuildReserveRequest,
  validateChallengeRequest,
  validatePagination,
  validateRecoveryRequest,
  validateWalletPurchaseRequest,
} from "./walletValidation.ts";

const CHALLENGE_TTL_SECONDS = 15 * 60;

export function walletJson(
  body: Record<string, unknown>,
  status = 200,
  extraHeaders?: Record<string, string>
): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff",
      "Strict-Transport-Security": "max-age=31536000; includeSubDomains",
      ...extraHeaders,
    },
  });
}

export function walletError(
  status: number,
  code: WalletErrorCode,
  message: string,
  extraHeaders?: Record<string, string>
): Response {
  return walletJson({ ok: false, error: { code, message } }, status, extraHeaders);
}

function getClientIp(request: Request): string {
  return (
    request.headers.get("CF-Connecting-IP") ??
    request.headers.get("X-Forwarded-For")?.split(",")[0]?.trim() ??
    "unknown"
  );
}

function readInt(value: string | undefined, fallback: number): number {
  const n = Number(value);
  return Number.isFinite(n) && n > 0 ? Math.trunc(n) : fallback;
}

function getExpectedPackageName(env: Env): string {
  return (env.APP_PACKAGE_NAME || EXPECTED_PACKAGE_NAME).trim();
}

function extractBearerToken(request: Request): string {
  const header = request.headers.get("Authorization") ?? "";
  if (!header.startsWith("Bearer ")) return "";
  return header.slice(7).trim();
}

async function requireAuth(request: Request, env: Env): Promise<AuthenticatedContext | Response> {
  const token = extractBearerToken(request);
  if (!token) {
    return walletError(401, "UNAUTHORIZED", "Authentication required.");
  }
  try {
    const auth = await authenticateBearerToken(env.DB, token);
    if (!auth) {
      return walletError(401, "UNAUTHORIZED", "Session token is invalid, expired, or revoked.");
    }
    return auth;
  } catch {
    return walletError(500, "DATABASE_ERROR", "Unable to verify session.");
  }
}

async function enforceLimit(params: {
  request: Request;
  env: Env;
  scope: string;
  maxRequests: number;
}): Promise<Response | null> {
  try {
    const rl = await checkRateLimit({
      db: params.env.DB,
      clientIp: getClientIp(params.request),
      scope: params.scope,
      windowSeconds: readInt(params.env.RATE_LIMIT_WINDOW_SECONDS, 60),
      maxRequests: params.maxRequests,
    });
    if (!rl.allowed) {
      return walletError(429, "RATE_LIMITED", "Too many requests. Please wait.", {
        "Retry-After": String(rl.retryAfterSeconds),
      });
    }
    return null;
  } catch {
    return walletError(500, "DATABASE_ERROR", "Database error while checking request rate limit.");
  }
}

function checkBillingSecrets(env: Env): { ok: true; myketPublicKey: string } | { ok: false; message: string } {
  const myketPublicKey = (env.MYKET_PUBLIC_KEY || "").trim();
  if (!myketPublicKey) {
    return { ok: false, message: "MYKET_PUBLIC_KEY is not configured." };
  }
  return { ok: true, myketPublicKey };
}

function isPlaceholderSecret(value: string): boolean {
  const upper = value.toUpperCase();
  return (
    upper.includes("YOUR_") ||
    upper.includes("REPLACE_") ||
    upper.includes("PLACEHOLDER") ||
    upper.includes("CHANGE_ME")
  );
}

/**
 * Resolves the active Myket S2S Partner API verification policy (Phase 10.2.1).
 *
 * Production fail-closed rules:
 * - When ENVIRONMENT is "production" or "prod":
 *   - MYKET_REQUIRE_API_VERIFY MUST explicitly be "true".
 *   - MYKET_ACCESS_TOKEN MUST be set, >= 8 chars, and non-placeholder.
 *   - Production NEVER silently downgrades to RSA-only verification.
 * - In development/test/local environments:
 *   - If MYKET_REQUIRE_API_VERIFY === "true", MYKET_ACCESS_TOKEN is strictly required.
 *   - Otherwise, S2S runs when MYKET_ACCESS_TOKEN is configured, and RSA-only is explicitly allowed when absent.
 */
export function resolveMyketVerificationPolicy(env: Env):
  | { ok: true; isProduction: boolean; requireApiVerify: boolean; myketAccessToken: string | null }
  | { ok: false; message: string } {
  const envName = (env.ENVIRONMENT || "").trim().toLowerCase();
  const isProduction = envName === "production" || envName === "prod";
  const requireRaw = (env.MYKET_REQUIRE_API_VERIFY || "").trim().toLowerCase();
  const requireApiVerify = requireRaw === "true";
  const rawToken = (env.MYKET_ACCESS_TOKEN || "").trim();

  if (isProduction) {
    if (!requireApiVerify) {
      return {
        ok: false,
        message: "Production billing requires MYKET_REQUIRE_API_VERIFY=true.",
      };
    }
    if (!rawToken || rawToken.length < 8 || isPlaceholderSecret(rawToken)) {
      return {
        ok: false,
        message: "Production billing requires a valid MYKET_ACCESS_TOKEN secret.",
      };
    }
    return { ok: true, isProduction: true, requireApiVerify: true, myketAccessToken: rawToken };
  }

  if (requireApiVerify && (!rawToken || rawToken.length < 8 || isPlaceholderSecret(rawToken))) {
    return {
      ok: false,
      message: "MYKET_ACCESS_TOKEN is required when MYKET_REQUIRE_API_VERIFY=true.",
    };
  }

  if (rawToken && (rawToken.length < 8 || isPlaceholderSecret(rawToken))) {
    return {
      ok: false,
      message: "Configured MYKET_ACCESS_TOKEN is invalid or a placeholder.",
    };
  }

  return {
    ok: true,
    isProduction: false,
    requireApiVerify,
    myketAccessToken: rawToken || null,
  };
}

function checkBuildSigningSecrets(
  env: Env
): { ok: true; keyId: string; privateKey: string } | { ok: false; message: string } {
  const keyId = (env.ENTITLEMENT_SIGNING_KEY_ID || "").trim();
  const privateKey = (env.ENTITLEMENT_SIGNING_PRIVATE_KEY || "").trim();
  if (!keyId || !privateKey) {
    return { ok: false, message: "Build authorization signing key is not configured." };
  }
  return { ok: true, keyId, privateKey };
}

async function buildAccountSnapshot(env: Env, userId: string, createdAt: string) {
  await expireStaleReservationsForUser(env.DB, userId);
  const wallet = await getWalletForUser(env.DB, userId);
  const sub = await getEffectiveSubscriptionForUser(env.DB, userId);
  return {
    user_id: userId,
    coin_balance: wallet?.coin_balance ?? 0,
    reserved_balance: wallet?.reserved_balance ?? 0,
    subscription_status: sub.status,
    subscription_start: sub.start,
    subscription_end: sub.end,
    unlimited_builds: sub.unlimitedBuilds,
    account_creation_date: createdAt,
    updated_at: wallet?.updated_at ?? createdAt,
  };
}

/**
 * POST /v1/account/anonymous
 * Creates a new anonymous account with exactly 3 free coins and a high-entropy recovery code.
 * The plaintext recovery code is returned EXACTLY ONCE here and is never stored or returned again.
 */
export async function handleCreateAnonymousAccount(request: Request, env: Env): Promise<Response> {
  if (request.method !== "POST") {
    return walletError(405, "INVALID_METHOD", "Use POST for /v1/account/anonymous.");
  }
  const limited = await enforceLimit({
    request,
    env,
    scope: "anon_signup",
    maxRequests: readInt(env.RATE_LIMIT_MAX_SIGNUP_REQUESTS, 10),
  });
  if (limited) return limited;

  try {
    const recoveryCode = generateRecoveryCode();
    const lookupHash = await computeRecoveryLookupHash(recoveryCode, env.RECOVERY_PEPPER);
    const { hash, version } = await hashRecoveryCode(recoveryCode);
    const sessionTtlDays = readInt(env.SESSION_TTL_DAYS, DEFAULT_SESSION_TTL_DAYS);

    const created = await createAnonymousAccount({
      db: env.DB,
      recoveryCodeHash: hash,
      recoveryLookupHash: lookupHash,
      recoveryHashVersion: version,
      sessionTtlDays,
    });

    return walletJson(
      {
        ok: true,
        user_id: created.userId,
        auth_token: created.sessionToken,
        session_expires_at: created.sessionExpiresAt,
        recovery_code: recoveryCode,
        initial_coins_granted: INITIAL_FREE_COINS,
        coin_balance: created.coinBalance,
        reserved_balance: 0,
        subscription_status: "NONE",
        subscription_start: null,
        subscription_end: null,
        unlimited_builds: false,
        account_creation_date: created.createdAt,
      },
      201
    );
  } catch {
    return walletError(500, "DATABASE_ERROR", "Unable to create anonymous account.");
  }
}

/**
 * POST /v1/account/recover
 * Recovers an account using the user's recovery code, rotates all old sessions, and issues a fresh token.
 * Generic error message prevents account enumeration. Never returns the recovery code.
 */
export async function handleRecoverAccount(request: Request, env: Env): Promise<Response> {
  if (request.method !== "POST") {
    return walletError(405, "INVALID_METHOD", "Use POST for /v1/account/recover.");
  }
  const limited = await enforceLimit({
    request,
    env,
    scope: "acct_recover",
    maxRequests: readInt(env.RATE_LIMIT_MAX_RECOVER_REQUESTS, 5),
  });
  if (limited) return limited;

  const jsonRes = await readBoundedWalletJson(request);
  if (!jsonRes.ok) {
    return walletError(jsonRes.status, jsonRes.code, jsonRes.message);
  }

  const parsed = validateRecoveryRequest(jsonRes.value);
  if (!parsed.ok) {
    return walletError(401, "INVALID_RECOVERY_CODE", "Invalid recovery code.");
  }

  try {
    const lookupHash = await computeRecoveryLookupHash(parsed.value.recoveryCode, env.RECOVERY_PEPPER);
    const user = await findUserByRecoveryLookup(env.DB, lookupHash);
    if (!user) {
      return walletError(401, "INVALID_RECOVERY_CODE", "Invalid recovery code.");
    }

    const hashMatches = await verifyRecoveryCodeHash(parsed.value.recoveryCode, user.recovery_code_hash);
    if (!hashMatches) {
      return walletError(401, "INVALID_RECOVERY_CODE", "Invalid recovery code.");
    }

    if (parsed.value.optionalUserId && parsed.value.optionalUserId !== user.id) {
      return walletError(401, "INVALID_RECOVERY_CODE", "Invalid recovery code.");
    }

    if (user.status !== "ACTIVE") {
      return walletError(403, "ACCOUNT_SUSPENDED", "This account is suspended.");
    }

    const sessionTtlDays = readInt(env.SESSION_TTL_DAYS, DEFAULT_SESSION_TTL_DAYS);
    const rotated = await rotateSessionOnRecovery({
      db: env.DB,
      userId: user.id,
      sessionTtlDays,
    });
    const snapshot = await buildAccountSnapshot(env, user.id, user.created_at);

    return walletJson({
      ok: true,
      auth_token: rotated.sessionToken,
      session_expires_at: rotated.sessionExpiresAt,
      ...snapshot,
    });
  } catch {
    return walletError(500, "DATABASE_ERROR", "Unable to process account recovery.");
  }
}

/**
 * GET /v1/account/me
 */
export async function handleAccountMe(request: Request, env: Env): Promise<Response> {
  if (request.method !== "GET") {
    return walletError(405, "INVALID_METHOD", "Use GET for /v1/account/me.");
  }
  const limited = await enforceLimit({
    request,
    env,
    scope: "wallet_read",
    maxRequests: readInt(env.RATE_LIMIT_MAX_WALLET_REQUESTS, 60),
  });
  if (limited) return limited;

  const auth = await requireAuth(request, env);
  if (auth instanceof Response) return auth;

  try {
    const snapshot = await buildAccountSnapshot(env, auth.user.id, auth.user.created_at);
    return walletJson({ ok: true, ...snapshot });
  } catch {
    return walletError(500, "DATABASE_ERROR", "Unable to load account details.");
  }
}

/**
 * GET /v1/wallet
 */
export async function handleGetWallet(request: Request, env: Env): Promise<Response> {
  if (request.method !== "GET") {
    return walletError(405, "INVALID_METHOD", "Use GET for /v1/wallet.");
  }
  const limited = await enforceLimit({
    request,
    env,
    scope: "wallet_read",
    maxRequests: readInt(env.RATE_LIMIT_MAX_WALLET_REQUESTS, 60),
  });
  if (limited) return limited;

  const auth = await requireAuth(request, env);
  if (auth instanceof Response) return auth;

  try {
    const snapshot = await buildAccountSnapshot(env, auth.user.id, auth.user.created_at);
    return walletJson({
      ok: true,
      ...snapshot,
      supported_products: ALL_WALLET_PRODUCT_IDS,
    });
  } catch {
    return walletError(500, "DATABASE_ERROR", "Unable to load wallet balance.");
  }
}

/**
 * GET /v1/wallet/transactions?limit=25&offset=0
 */
export async function handleGetWalletTransactions(request: Request, env: Env): Promise<Response> {
  if (request.method !== "GET") {
    return walletError(405, "INVALID_METHOD", "Use GET for /v1/wallet/transactions.");
  }
  const limited = await enforceLimit({
    request,
    env,
    scope: "wallet_read",
    maxRequests: readInt(env.RATE_LIMIT_MAX_WALLET_REQUESTS, 60),
  });
  if (limited) return limited;

  const auth = await requireAuth(request, env);
  if (auth instanceof Response) return auth;

  try {
    await expireStaleReservationsForUser(env.DB, auth.user.id);
    const { limit, offset } = validatePagination(new URL(request.url));
    const page = await listLedgerForUser({ db: env.DB, userId: auth.user.id, limit, offset });

    return walletJson({
      ok: true,
      user_id: auth.user.id,
      total: page.total,
      limit,
      offset,
      transactions: page.entries.map((entry) => ({
        id: entry.id,
        transaction_type: entry.transaction_type,
        amount: entry.amount,
        balance_after: entry.balance_after,
        reference_id: entry.reference_id,
        metadata: safeJsonParse(entry.metadata_json),
        created_at: entry.created_at,
      })),
    });
  } catch {
    return walletError(500, "DATABASE_ERROR", "Unable to load wallet transactions.");
  }
}

/**
 * POST /v1/billing/challenge
 * Phase 10.2: requires authentication AND a valid specific wallet product_id.
 * Every issued challenge is bound to (user_id, product_id, package_name, expires_at, single-use).
 */
export async function handleWalletChallenge(request: Request, env: Env): Promise<Response> {
  if (request.method !== "POST") {
    return walletError(405, "INVALID_METHOD", "Use POST for /v1/billing/challenge.");
  }
  const limited = await enforceLimit({
    request,
    env,
    scope: "challenge",
    maxRequests: readInt(env.RATE_LIMIT_MAX_CHALLENGE_REQUESTS, 30),
  });
  if (limited) return limited;

  const auth = await requireAuth(request, env);
  if (auth instanceof Response) return auth;

  const jsonRes = await readBoundedWalletJson(request);
  if (!jsonRes.ok) {
    return walletError(jsonRes.status, jsonRes.code, jsonRes.message);
  }
  const parsed = validateChallengeRequest(jsonRes.value);
  if (!parsed.ok) {
    return walletError(parsed.status, parsed.code, parsed.message);
  }

  const packageName = getExpectedPackageName(env);
  const challenge = `bsz_ch_${randomHex(24)}`;
  try {
    const { expiresAt } = await createWalletChallenge({
      db: env.DB,
      challengeRaw: challenge,
      userId: auth.user.id,
      packageName,
      productId: parsed.value.productId,
      ttlSeconds: CHALLENGE_TTL_SECONDS,
    });
    return walletJson({
      ok: true,
      challenge,
      expires_at: expiresAt,
      package_name: packageName,
      product_id: parsed.value.productId,
      user_id: auth.user.id,
    });
  } catch {
    return walletError(500, "DATABASE_ERROR", "Unable to persist verification challenge.");
  }
}

function challengeReasonMessage(reason: ChallengeValidationStatus): string {
  switch (reason) {
    case "user_mismatch":
      return "Verification challenge does not belong to this account.";
    case "product_mismatch":
      return "Verification challenge does not match this product.";
    case "package_mismatch":
      return "Verification challenge does not match this application package.";
    case "purchase_mismatch":
      return "Recovery challenge is not bound to this purchase.";
    case "expired":
      return "Verification challenge has expired.";
    case "reused":
      return "Verification challenge has already been used.";
    default:
      return "Verification challenge is missing or invalid.";
  }
}

/**
 * POST /v1/billing/challenge/recovery
 * Phase 10.2.1: Safely issues a fresh, single-use, purchase-bound recovery challenge for a genuinely paid
 * Myket purchase whose original server-issued `developerPayload` challenge expired while offline.
 *
 * Security guarantees:
 * - Requires Bearer auth and exact `inapp` SKU/package validation.
 * - Enforces production Myket S2S verification policy (fails closed if misconfigured).
 * - Verifies Myket RSA signature AND official Myket Partner API (when configured/required).
 * - Rejects cross-account recovery, wrong SKU/package, invalid receipts, or already-used non-recovery challenges.
 * - Returns `already_processed: true` if this exact purchase was already durably credited to THIS user.
 */
export async function handleWalletRecoveryChallenge(request: Request, env: Env): Promise<Response> {
  if (request.method !== "POST") {
    return walletError(405, "INVALID_METHOD", "Use POST for /v1/billing/challenge/recovery.");
  }
  const limited = await enforceLimit({
    request,
    env,
    scope: "challenge",
    maxRequests: readInt(env.RATE_LIMIT_MAX_CHALLENGE_REQUESTS, 30),
  });
  if (limited) return limited;

  const auth = await requireAuth(request, env);
  if (auth instanceof Response) return auth;

  const cfg = checkBillingSecrets(env);
  if (!cfg.ok) {
    return walletError(503, "SERVER_MISCONFIGURED", cfg.message);
  }
  const policy = resolveMyketVerificationPolicy(env);
  if (!policy.ok) {
    return walletError(503, "SERVER_MISCONFIGURED", policy.message);
  }

  const jsonRes = await readBoundedWalletJson(request);
  if (!jsonRes.ok) {
    return walletError(jsonRes.status, jsonRes.code, jsonRes.message);
  }
  const expectedPackageName = getExpectedPackageName(env);
  const parsed = validateWalletPurchaseRequest(jsonRes.value, expectedPackageName);
  if (!parsed.ok) {
    return walletError(parsed.status, parsed.code, parsed.message);
  }
  const input = parsed.value;

  const rsaValid = await verifyMyketRsaSignature(cfg.myketPublicKey, input.originalJson, input.signature);
  if (!rsaValid) {
    return walletError(403, "INVALID_MYKET_SIGNATURE", "Myket purchase signature verification failed.");
  }

  if (policy.myketAccessToken) {
    const apiRes = await verifyPurchaseWithMyketApi({
      packageName: input.packageName,
      expectedPackageName,
      productId: input.productId,
      purchaseToken: input.purchaseToken,
      accessToken: policy.myketAccessToken,
      fetchImpl: env.__MYKET_FETCH,
    });
    if (!apiRes.ok) {
      if (apiRes.reason === "UNAVAILABLE") {
        return walletError(503, "MYKET_API_UNAVAILABLE", "Myket verification service is temporarily unavailable.");
      }
      return walletError(403, "MYKET_API_REJECTED", "Myket server rejected this purchase.");
    }
    if (
      apiRes.developerPayload &&
      input.developerPayload &&
      apiRes.developerPayload.trim() !== input.developerPayload
    ) {
      return walletError(403, "INVALID_CHALLENGE", "Myket API developerPayload mismatch.");
    }
  }

  const ids = await computeTransactionIdentifiers({
    packageName: input.packageName,
    productId: input.productId,
    orderId: input.orderId,
    purchaseToken: input.purchaseToken,
  });

  try {
    const existing = await findWalletPurchase(env.DB, ids.transactionId, ids.purchaseTokenHash);
    if (existing) {
      if (existing.user_id !== auth.user.id) {
        return walletError(
          409,
          "PURCHASE_ALREADY_OWNED_BY_OTHER_ACCOUNT",
          "This purchase is already linked to another account."
        );
      }
      if (existing.verification_status === "REVOKED") {
        return walletError(403, "ENTITLEMENT_REVOKED", "This purchase is no longer valid.");
      }
      return walletJson({
        ok: true,
        already_processed: true,
        safe_to_consume: true,
        challenge: null,
        product_id: input.productId,
        package_name: input.packageName,
      });
    }

    const newChallenge = `bsz_ch_${randomHex(24)}`;
    const issued = await issueRecoveryChallengeAtomically({
      db: env.DB,
      originalChallengeRaw: input.developerPayload,
      newChallengeRaw: newChallenge,
      userId: auth.user.id,
      packageName: input.packageName,
      productId: input.productId,
      purchaseTokenHash: ids.purchaseTokenHash,
      ttlSeconds: CHALLENGE_TTL_SECONDS,
    });

    if (issued.outcome === "unverifiable") {
      return walletError(
        409,
        "RECOVERY_OWNERSHIP_UNVERIFIABLE",
        "Purchase does not carry a verifiable server-issued ownership challenge."
      );
    }
    if (issued.outcome === "invalid") {
      return walletError(409, "INVALID_CHALLENGE", challengeReasonMessage(issued.reason));
    }
    if (issued.outcome === "not_expired") {
      return walletJson({
        ok: true,
        challenge: input.developerPayload,
        expires_at: issued.expiresAt,
        package_name: input.packageName,
        product_id: input.productId,
        user_id: auth.user.id,
        recovery: false,
      });
    }

    return walletJson({
      ok: true,
      challenge: newChallenge,
      expires_at: issued.expiresAt,
      package_name: input.packageName,
      product_id: input.productId,
      user_id: auth.user.id,
      recovery: true,
    });
  } catch {
    return walletError(500, "DATABASE_ERROR", "Unable to issue recovery verification challenge.");
  }
}

/**
 * Shared security pipeline used identically by BOTH `/v1/billing/verify` and `/v1/billing/restore`:
 * 1. Strict request + signed-receipt validation (`item_type = "inapp"` only, BUY_VIP rejected, package match).
 * 2. Official Myket RSA signature verification over the exact `originalJson`.
 * 3. Official Myket Partner S2S API verification (`MYKET_ACCESS_TOKEN`; mandatory when `MYKET_REQUIRE_API_VERIFY=true`).
 * 4. Cross-account ownership & revocation check against D1.
 * 5. Mandatory single-use server challenge validation bound to (user_id, product_id, package_name, unexpired)
 *    for ALL brand-new purchases — prevents replay and prevents `/v1/billing/restore` from bypassing checks.
 * 6. Single atomic D1 `db.batch()` committing challenge consumption + purchase + wallet/ledger (or BUY_MONTH upsert).
 */
async function verifyAndPersistWalletPurchase(params: {
  env: Env;
  auth: AuthenticatedContext;
  body: Record<string, unknown>;
  mode: "verify" | "restore";
}): Promise<Response> {
  const { env, auth, body, mode } = params;
  const cfg = checkBillingSecrets(env);
  if (!cfg.ok) {
    return walletError(503, "SERVER_MISCONFIGURED", cfg.message);
  }
  const policy = resolveMyketVerificationPolicy(env);
  if (!policy.ok) {
    return walletError(503, "SERVER_MISCONFIGURED", policy.message);
  }

  const expectedPackageName = getExpectedPackageName(env);
  const parsed = validateWalletPurchaseRequest(body, expectedPackageName);
  if (!parsed.ok) {
    return walletError(parsed.status, parsed.code, parsed.message);
  }
  const input = parsed.value;

  // 1. Always verify official Myket RSA signature over the exact originalJson.
  const rsaValid = await verifyMyketRsaSignature(cfg.myketPublicKey, input.originalJson, input.signature);
  if (!rsaValid) {
    return walletError(403, "INVALID_MYKET_SIGNATURE", "Myket purchase signature verification failed.");
  }

  let verificationMethod: "rsa_signature" | "rsa_and_myket_api" = "rsa_signature";
  let effectivePurchaseTime = input.purchaseTime;
  if (policy.myketAccessToken) {
    const apiRes = await verifyPurchaseWithMyketApi({
      packageName: input.packageName,
      expectedPackageName,
      productId: input.productId,
      purchaseToken: input.purchaseToken,
      accessToken: policy.myketAccessToken,
      fetchImpl: env.__MYKET_FETCH,
    });
    if (!apiRes.ok) {
      if (apiRes.reason === "UNAVAILABLE") {
        return walletError(503, "MYKET_API_UNAVAILABLE", "Myket verification service is temporarily unavailable.");
      }
      return walletError(403, "MYKET_API_REJECTED", "Myket server rejected this purchase.");
    }
    // If Myket Partner API returns a developerPayload, ensure it matches signed receipt when both are present.
    if (
      apiRes.developerPayload &&
      input.developerPayload &&
      apiRes.developerPayload.trim() !== input.developerPayload
    ) {
      return walletError(403, "INVALID_CHALLENGE", "Myket API developerPayload mismatch.");
    }
    verificationMethod = "rsa_and_myket_api";
    if (apiRes.purchaseTime > 0) {
      effectivePurchaseTime = apiRes.purchaseTime;
    }
  }

  // 3. Deterministic hashed identity (never store raw purchase tokens).
  const ids = await computeTransactionIdentifiers({
    packageName: input.packageName,
    productId: input.productId,
    orderId: input.orderId,
    purchaseToken: input.purchaseToken,
  });

  try {
    const existing = await findWalletPurchase(env.DB, ids.transactionId, ids.purchaseTokenHash);
    let challengeHashToConsume: string | null = null;

    if (existing) {
      if (existing.user_id !== auth.user.id) {
        return walletError(
          409,
          "PURCHASE_ALREADY_OWNED_BY_OTHER_ACCOUNT",
          "This purchase is already linked to another account."
        );
      }
      if (existing.verification_status === "REVOKED") {
        return walletError(403, "ENTITLEMENT_REVOKED", "This purchase is no longer valid.");
      }
      // Already durably committed for THIS user: idempotent replay skips single-use challenge consumption.
    } else {
      // Brand-new transaction on either verify OR restore MUST carry a valid server-issued challenge
      // bound to this exact (user_id, product_id, package_name), unexpired and unused.
      // When a caller supplies a different `challenge` than `receipt.developerPayload`, it is accepted
      // ONLY if D1 proves it is a purchase-bound recovery challenge (`bound_purchase_token_hash`).
      const hasRecoveryOverride =
        Boolean(input.challenge) &&
        input.developerPayload.startsWith("bsz_ch_") &&
        input.challenge !== input.developerPayload;
      const challengeToCheck = hasRecoveryOverride
        ? input.challenge!
        : (input.developerPayload.startsWith("bsz_ch_") ? input.developerPayload : (input.challenge ?? ""));

      if (!challengeToCheck) {
        return walletError(
          400,
          "CHALLENGE_REQUIRED",
          "A server-issued verification challenge is required for new purchases."
        );
      }

      const inspected = await inspectWalletChallenge({
        db: env.DB,
        challengeRaw: challengeToCheck,
        userId: auth.user.id,
        productId: input.productId,
        packageName: input.packageName,
        purchaseTokenHash: ids.purchaseTokenHash,
      });
      if (inspected.status !== "valid") {
        const code: WalletErrorCode = inspected.status === "expired" ? "CHALLENGE_EXPIRED" : "INVALID_CHALLENGE";
        return walletError(409, code, challengeReasonMessage(inspected.status));
      }
      if (hasRecoveryOverride && inspected.boundPurchaseTokenHash !== ids.purchaseTokenHash) {
        return walletError(
          409,
          "INVALID_CHALLENGE",
          "Challenge does not match the signed receipt developerPayload."
        );
      }
      challengeHashToConsume = inspected.challengeHash;
    }

    const applied = await applyVerifiedWalletPurchase({
      db: env.DB,
      userId: auth.user.id,
      transactionId: ids.transactionId,
      purchaseTokenHash: ids.purchaseTokenHash,
      productId: input.productId,
      itemType: "inapp",
      packageName: input.packageName,
      purchaseTime: effectivePurchaseTime,
      verificationMethod,
      challengeHashToConsume,
    });

    if (applied.outcome === "cross_account") {
      return walletError(
        409,
        "PURCHASE_ALREADY_OWNED_BY_OTHER_ACCOUNT",
        "This purchase is already linked to another account."
      );
    }
    if (applied.outcome === "revoked") {
      return walletError(403, "ENTITLEMENT_REVOKED", "This purchase is no longer valid.");
    }
    if (applied.outcome === "invalid_challenge") {
      const code: WalletErrorCode = applied.reason === "expired" ? "CHALLENGE_EXPIRED" : "INVALID_CHALLENGE";
      return walletError(409, code, challengeReasonMessage(applied.reason));
    }

    const snapshot = await buildAccountSnapshot(env, auth.user.id, auth.user.created_at);
    return walletJson({
      ok: true,
      ...(mode === "restore" ? { restored: true } : {}),
      product_id: input.productId,
      item_type: "inapp",
      transaction_id: ids.transactionId,
      coins_granted: applied.outcome === "credited" ? applied.coinsGranted : 0,
      expected_coins_for_product: coinAmountForProduct(input.productId),
      already_processed: applied.alreadyProcessed,
      safe_to_consume: true,
      verification_method: verificationMethod,
      subscription_stacking_policy: MONTHLY_SUBSCRIPTION_STACKING_POLICY,
      ...snapshot,
    });
  } catch {
    return walletError(500, "DATABASE_ERROR", "Database error while processing verified purchase.");
  }
}

/**
 * POST /v1/billing/verify
 */
export async function handleWalletPurchaseVerify(request: Request, env: Env): Promise<Response> {
  if (request.method !== "POST") {
    return walletError(405, "INVALID_METHOD", "Use POST for /v1/billing/verify.");
  }
  const limited = await enforceLimit({
    request,
    env,
    scope: "verify",
    maxRequests: readInt(env.RATE_LIMIT_MAX_VERIFY_REQUESTS, 20),
  });
  if (limited) return limited;

  const auth = await requireAuth(request, env);
  if (auth instanceof Response) return auth;

  const jsonRes = await readBoundedWalletJson(request);
  if (!jsonRes.ok) {
    return walletError(jsonRes.status, jsonRes.code, jsonRes.message);
  }

  return verifyAndPersistWalletPurchase({ env, auth, body: jsonRes.value, mode: "verify" });
}

/**
 * POST /v1/billing/restore
 * - With receipt payload: routes through the EXACT same verifyAndPersistWalletPurchase pipeline as /v1/billing/verify.
 * - With empty/no-receipt body: refreshes and returns authoritative server-side wallet + subscription state.
 */
export async function handleWalletRestore(request: Request, env: Env): Promise<Response> {
  if (request.method !== "POST") {
    return walletError(405, "INVALID_METHOD", "Use POST for /v1/billing/restore.");
  }
  const limited = await enforceLimit({
    request,
    env,
    scope: "restore",
    maxRequests: readInt(env.RATE_LIMIT_MAX_VERIFY_REQUESTS, 20),
  });
  if (limited) return limited;

  const auth = await requireAuth(request, env);
  if (auth instanceof Response) return auth;

  const jsonRes = await readBoundedWalletJson(request);
  if (!jsonRes.ok) {
    if (jsonRes.code === "MALFORMED_JSON") {
      try {
        const snapshot = await buildAccountSnapshot(env, auth.user.id, auth.user.created_at);
        const history = await listUserSubscriptionPurchases(env.DB, auth.user.id);
        return walletJson({
          ok: true,
          restored: true,
          restored_purchases_count: history.length,
          ...snapshot,
        });
      } catch {
        return walletError(500, "DATABASE_ERROR", "Unable to refresh wallet state.");
      }
    }
    return walletError(jsonRes.status, jsonRes.code, jsonRes.message);
  }

  if (jsonRes.value.original_json || jsonRes.value.originalJson) {
    return verifyAndPersistWalletPurchase({ env, auth, body: jsonRes.value, mode: "restore" });
  }

  try {
    const snapshot = await buildAccountSnapshot(env, auth.user.id, auth.user.created_at);
    const history = await listUserSubscriptionPurchases(env.DB, auth.user.id);
    return walletJson({
      ok: true,
      restored: true,
      restored_purchases_count: history.length,
      ...snapshot,
    });
  } catch {
    return walletError(500, "DATABASE_ERROR", "Unable to refresh wallet state.");
  }
}

/**
 * POST /v1/build/reserve
 * Reserves 1 coin atomically OR authorizes 0-coin build under an active BUY_MONTH subscription.
 */
export async function handleBuildReserve(request: Request, env: Env): Promise<Response> {
  if (request.method !== "POST") {
    return walletError(405, "INVALID_METHOD", "Use POST for /v1/build/reserve.");
  }
  const limited = await enforceLimit({
    request,
    env,
    scope: "build_reserve",
    maxRequests: readInt(env.RATE_LIMIT_MAX_BUILD_REQUESTS, 30),
  });
  if (limited) return limited;

  const auth = await requireAuth(request, env);
  if (auth instanceof Response) return auth;

  const jsonRes = await readBoundedWalletJson(request);
  if (!jsonRes.ok) {
    return walletError(jsonRes.status, jsonRes.code, jsonRes.message);
  }
  const parsed = validateBuildReserveRequest(jsonRes.value);
  if (!parsed.ok) {
    return walletError(parsed.status, parsed.code, parsed.message);
  }

  try {
    const res = await reserveBuildAtomically({
      db: env.DB,
      userId: auth.user.id,
      idempotencyKey: parsed.value.idempotencyKey,
      ttlSeconds: BUILD_RESERVATION_TTL_SECONDS,
    });

    if (res.outcome === "insufficient_coins") {
      return walletJson(
        {
          ok: false,
          error: {
            code: "INSUFFICIENT_COINS",
            message: "Insufficient coins to build an APK.",
          },
          coin_balance: res.coinBalance,
          reserved_balance: res.reservedBalance,
        },
        402
      );
    }

    const r = res.reservation;
    let buildAuth: Record<string, unknown> | null = null;
    const signCfg = checkBuildSigningSecrets(env);
    if (signCfg.ok) {
      buildAuth = await signBuildAuthorization({
        reservationId: r.reservation_id,
        userId: auth.user.id,
        authorizationType: r.authorization_type,
        costCoins: r.reserved_coins,
        issuedAt: r.created_at,
        expiresAt: r.expires_at,
        keyId: signCfg.keyId,
        privateKeyPkcs8Base64: signCfg.privateKey,
      });
    }

    return walletJson({
      ok: true,
      reservation_id: r.reservation_id,
      status: r.status,
      authorization_type: r.authorization_type,
      cost_coins: r.reserved_coins,
      expires_at: r.expires_at,
      already_existed: res.alreadyExisted,
      coin_balance: res.coinBalance,
      reserved_balance: res.reservedBalance,
      build_authorization: buildAuth,
    });
  } catch {
    return walletError(500, "DATABASE_ERROR", "Unable to reserve build authorization.");
  }
}

/**
 * POST /v1/build/complete
 */
export async function handleBuildComplete(request: Request, env: Env): Promise<Response> {
  if (request.method !== "POST") {
    return walletError(405, "INVALID_METHOD", "Use POST for /v1/build/complete.");
  }
  const limited = await enforceLimit({
    request,
    env,
    scope: "build_finalize",
    maxRequests: readInt(env.RATE_LIMIT_MAX_BUILD_REQUESTS, 40),
  });
  if (limited) return limited;

  const auth = await requireAuth(request, env);
  if (auth instanceof Response) return auth;

  const jsonRes = await readBoundedWalletJson(request);
  if (!jsonRes.ok) {
    return walletError(jsonRes.status, jsonRes.code, jsonRes.message);
  }
  const parsed = validateBuildFinalizeRequest(jsonRes.value);
  if (!parsed.ok) {
    return walletError(parsed.status, parsed.code, parsed.message);
  }

  try {
    const res = await completeBuildReservation({
      db: env.DB,
      userId: auth.user.id,
      reservationId: parsed.value.reservationId,
      idempotencyKey: parsed.value.idempotencyKey,
    });

    if (res.outcome === "not_found") {
      return walletError(404, "RESERVATION_NOT_FOUND", "Build reservation not found.");
    }
    if (res.outcome === "expired") {
      return walletError(409, "RESERVATION_EXPIRED", "Build reservation has expired and any held coin was refunded.");
    }
    if (res.outcome === "conflict") {
      return walletError(409, "RESERVATION_STATE_CONFLICT", `Reservation cannot be completed from state ${res.status}.`);
    }

    return walletJson({
      ok: true,
      reservation_id: res.reservation.reservation_id,
      status: res.reservation.status,
      authorization_type: res.reservation.authorization_type,
      cost_coins: res.reservation.reserved_coins,
      already_completed: res.alreadyCompleted,
      coin_balance: res.coinBalance,
      reserved_balance: res.reservedBalance,
    });
  } catch {
    return walletError(500, "DATABASE_ERROR", "Unable to complete build reservation.");
  }
}

/**
 * POST /v1/build/cancel
 */
export async function handleBuildCancel(request: Request, env: Env): Promise<Response> {
  if (request.method !== "POST") {
    return walletError(405, "INVALID_METHOD", "Use POST for /v1/build/cancel.");
  }
  const limited = await enforceLimit({
    request,
    env,
    scope: "build_finalize",
    maxRequests: readInt(env.RATE_LIMIT_MAX_BUILD_REQUESTS, 40),
  });
  if (limited) return limited;

  const auth = await requireAuth(request, env);
  if (auth instanceof Response) return auth;

  const jsonRes = await readBoundedWalletJson(request);
  if (!jsonRes.ok) {
    return walletError(jsonRes.status, jsonRes.code, jsonRes.message);
  }
  const parsed = validateBuildFinalizeRequest(jsonRes.value);
  if (!parsed.ok) {
    return walletError(parsed.status, parsed.code, parsed.message);
  }

  try {
    const res = await cancelBuildReservation({
      db: env.DB,
      userId: auth.user.id,
      reservationId: parsed.value.reservationId,
      idempotencyKey: parsed.value.idempotencyKey,
    });

    if (res.outcome === "not_found") {
      return walletError(404, "RESERVATION_NOT_FOUND", "Build reservation not found.");
    }
    if (res.outcome === "conflict") {
      return walletError(409, "RESERVATION_STATE_CONFLICT", `Reservation cannot be cancelled from state ${res.status}.`);
    }

    return walletJson({
      ok: true,
      reservation_id: res.reservation.reservation_id,
      status: res.reservation.status,
      refunded: res.refunded,
      already_cancelled: res.alreadyCancelled,
      coin_balance: res.coinBalance,
      reserved_balance: res.reservedBalance,
    });
  } catch {
    return walletError(500, "DATABASE_ERROR", "Unable to cancel build reservation.");
  }
}

function safeJsonParse(raw: string | null): unknown {
  if (!raw) return null;
  try {
    return JSON.parse(raw);
  } catch {
    return null;
  }
}
