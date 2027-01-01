import { isValidRecoveryCodeFormat, normalizeRecoveryCode } from "./security.ts";
import { MAX_BODY_BYTES } from "./types.ts";
import {
  WALLET_ITEM_TYPE_INAPP,
  isWalletProductId,
  type BarnamehSazWalletProductId,
  type WalletErrorCode,
  type WalletPurchaseInput,
} from "./walletTypes.ts";

export type WalletValidationResult<T> =
  | { ok: true; value: T }
  | { ok: false; status: number; code: WalletErrorCode; message: string };

const MAX_JSON_FIELD_LEN = 4096;
const MAX_IDEMPOTENCY_KEY_LEN = 128;

export async function readBoundedWalletJson(
  request: Request
): Promise<WalletValidationResult<Record<string, unknown>>> {
  const contentLength = request.headers.get("Content-Length");
  if (contentLength !== null) {
    const parsedLen = Number(contentLength);
    if (Number.isFinite(parsedLen) && parsedLen > MAX_BODY_BYTES) {
      return { ok: false, status: 413, code: "BODY_TOO_LARGE", message: "Request body exceeds maximum allowed size." };
    }
  }

  let rawText: string;
  try {
    rawText = await request.text();
  } catch {
    return { ok: false, status: 400, code: "MALFORMED_JSON", message: "Unable to read request body." };
  }

  if (!rawText.trim()) {
    return { ok: false, status: 400, code: "MALFORMED_JSON", message: "Request body must be valid JSON." };
  }
  if (new TextEncoder().encode(rawText).byteLength > MAX_BODY_BYTES) {
    return { ok: false, status: 413, code: "BODY_TOO_LARGE", message: "Request body exceeds maximum allowed size." };
  }

  try {
    const parsed = JSON.parse(rawText) as unknown;
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
      return { ok: false, status: 400, code: "MALFORMED_JSON", message: "Request body must be a JSON object." };
    }
    return { ok: true, value: parsed as Record<string, unknown> };
  } catch {
    return { ok: false, status: 400, code: "MALFORMED_JSON", message: "Malformed JSON body." };
  }
}

/**
 * Validates a challenge creation request.
 * Phase 10.2: every challenge MUST be explicitly bound to a specific wallet SKU (never "WALLET"/"ANY").
 */
export function validateChallengeRequest(
  body: Record<string, unknown>
): WalletValidationResult<{ productId: BarnamehSazWalletProductId }> {
  const rawProductId = asNonEmptyString(body.product_id ?? body.productId, 80);
  if (!rawProductId || !isWalletProductId(rawProductId)) {
    return {
      ok: false,
      status: 400,
      code: "INVALID_PRODUCT_ID",
      message: "A valid BarnamehSaz wallet product_id is required to issue a challenge.",
    };
  }
  return { ok: true, value: { productId: rawProductId } };
}

/**
 * Validates a BarnamehSaz coin pack or monthly subscription (BUY_MONTH) purchase receipt.
 * Authoritative fields (packageName, productId, purchaseState, purchaseToken, orderId, purchaseTime, developerPayload)
 * are parsed strictly from the RSA-signed `originalJson` string.
 * Phase 10.2 policy: ALL 5 wallet SKUs including BUY_MONTH MUST use `item_type = "inapp"` ONLY (`"subs"` is rejected).
 * Any client-supplied coin quantities, balances, or subscription durations are completely ignored.
 */
export function validateWalletPurchaseRequest(
  body: Record<string, unknown>,
  expectedPackageName: string
): WalletValidationResult<WalletPurchaseInput> {
  const originalJson = asNonEmptyString(body.original_json ?? body.originalJson, MAX_JSON_FIELD_LEN);
  const signature = asNonEmptyString(body.signature, MAX_JSON_FIELD_LEN);
  const rawItemType = asNonEmptyString(body.item_type ?? body.itemType, 16) ?? WALLET_ITEM_TYPE_INAPP;
  const challenge = asOptionalString(body.challenge, 128);

  if (!originalJson || !signature) {
    return {
      ok: false,
      status: 400,
      code: "VALIDATION_ERROR",
      message: "Both original_json and signature are required.",
    };
  }

  // Strictly enforce `inapp` ONLY for all wallet SKUs including BUY_MONTH (no Myket auto-renewing subs).
  if (rawItemType.toLowerCase() !== WALLET_ITEM_TYPE_INAPP) {
    return {
      ok: false,
      status: 400,
      code: "INVALID_ITEM_TYPE",
      message: "All BarnamehSaz wallet products including BUY_MONTH must use item_type 'inapp'.",
    };
  }

  let receipt: Record<string, unknown>;
  try {
    const parsed = JSON.parse(originalJson) as unknown;
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
      return { ok: false, status: 400, code: "MALFORMED_JSON", message: "original_json must be a JSON object." };
    }
    receipt = parsed as Record<string, unknown>;
  } catch {
    return { ok: false, status: 400, code: "MALFORMED_JSON", message: "original_json is not valid JSON." };
  }

  const packageName = asNonEmptyString(receipt.packageName, 160);
  const productId = asNonEmptyString(receipt.productId, 80);
  const purchaseToken = asNonEmptyString(receipt.purchaseToken, 1024);
  const orderId = asNonEmptyString(receipt.orderId, 200) ?? "";
  const developerPayload = typeof receipt.developerPayload === "string" ? receipt.developerPayload.trim() : "";

  if (!packageName || packageName !== expectedPackageName) {
    return { ok: false, status: 400, code: "INVALID_PACKAGE_NAME", message: "Receipt package name does not match." };
  }

  // Strictly reject unknown SKUs (and generated-app BUY_VIP which is separate from BarnamehSaz wallet).
  if (!productId || !isWalletProductId(productId)) {
    return { ok: false, status: 400, code: "INVALID_PRODUCT_ID", message: "Product ID is not valid for BarnamehSaz wallet." };
  }

  // Reject inconsistent outer client fields if caller supplied them.
  const outerPkg = asOptionalString(body.package_name ?? body.packageName, 160);
  if (outerPkg && outerPkg !== packageName) {
    return { ok: false, status: 400, code: "INVALID_PACKAGE_NAME", message: "Request package_name does not match signed receipt." };
  }
  const outerSku = asOptionalString(body.product_id ?? body.productId, 80);
  if (outerSku && outerSku !== productId) {
    return { ok: false, status: 400, code: "INVALID_PRODUCT_ID", message: "Request product_id does not match signed receipt." };
  }

  if (!purchaseToken || purchaseToken.length < 6) {
    return { ok: false, status: 400, code: "VALIDATION_ERROR", message: "Receipt purchaseToken is missing or invalid." };
  }

  // If Myket receipt explicitly carries itemType / purchaseType = "subs", reject it as well.
  const receiptType = asOptionalString(receipt.itemType ?? receipt.type, 16);
  if (receiptType && receiptType.toLowerCase() !== WALLET_ITEM_TYPE_INAPP) {
    return {
      ok: false,
      status: 400,
      code: "INVALID_ITEM_TYPE",
      message: "Signed receipt item type must be 'inapp'.",
    };
  }

  const rawState = receipt.purchaseState;
  const purchaseState = typeof rawState === "number" && Number.isInteger(rawState) ? rawState : -1;
  if (purchaseState !== 0) {
    return { ok: false, status: 403, code: "INVALID_PURCHASE_STATE", message: "Purchase is not in a completed state." };
  }

  const rawTime = receipt.purchaseTime;
  const purchaseTime = typeof rawTime === "number" && Number.isFinite(rawTime) && rawTime >= 0
    ? Math.trunc(rawTime)
    : 0;

  // Note: When `challenge` differs from a signed `bsz_ch_` developerPayload, walletHandlers.ts
  // strictly rejects it UNLESS D1 proves `challenge` is a valid, unexpired, unused recovery
  // challenge bound to this exact (user_id, product_id, package_name, purchaseTokenHash).

  return {
    ok: true,
    value: {
      packageName,
      productId,
      itemType: WALLET_ITEM_TYPE_INAPP,
      orderId,
      purchaseToken,
      purchaseTime,
      purchaseState,
      developerPayload,
      originalJson,
      signature,
      challenge,
    },
  };
}

export function validateRecoveryRequest(
  body: Record<string, unknown>
): WalletValidationResult<{ recoveryCode: string; normalizedCode: string; optionalUserId?: string }> {
  const recoveryCode = asNonEmptyString(body.recovery_code ?? body.recoveryCode, 64);
  if (!recoveryCode || !isValidRecoveryCodeFormat(recoveryCode)) {
    return {
      ok: false,
      status: 401,
      code: "INVALID_RECOVERY_CODE",
      message: "Invalid recovery code.",
    };
  }
  const optionalUserId = asOptionalString(body.user_id ?? body.userId, 64);
  return {
    ok: true,
    value: {
      recoveryCode,
      normalizedCode: normalizeRecoveryCode(recoveryCode),
      optionalUserId,
    },
  };
}

export function validateBuildReserveRequest(
  body: Record<string, unknown>
): WalletValidationResult<{ idempotencyKey: string }> {
  const idempotencyKey = asNonEmptyString(body.idempotency_key ?? body.idempotencyKey, MAX_IDEMPOTENCY_KEY_LEN);
  if (!idempotencyKey || !/^[A-Za-z0-9_.:-]{8,128}$/.test(idempotencyKey)) {
    return {
      ok: false,
      status: 400,
      code: "VALIDATION_ERROR",
      message: "A valid idempotency_key (8-128 safe chars) is required.",
    };
  }
  return { ok: true, value: { idempotencyKey } };
}

export function validateBuildFinalizeRequest(
  body: Record<string, unknown>
): WalletValidationResult<{ reservationId: string; idempotencyKey: string }> {
  const reservationId = asNonEmptyString(body.reservation_id ?? body.reservationId, 64);
  const idempotencyKey = asNonEmptyString(body.idempotency_key ?? body.idempotencyKey, MAX_IDEMPOTENCY_KEY_LEN);
  if (!reservationId || !/^res_[a-f0-9]{16,48}$/.test(reservationId)) {
    return { ok: false, status: 400, code: "VALIDATION_ERROR", message: "A valid reservation_id is required." };
  }
  if (!idempotencyKey || !/^[A-Za-z0-9_.:-]{8,128}$/.test(idempotencyKey)) {
    return {
      ok: false,
      status: 400,
      code: "VALIDATION_ERROR",
      message: "A valid idempotency_key (8-128 safe chars) is required.",
    };
  }
  return { ok: true, value: { reservationId, idempotencyKey } };
}

export function validatePagination(url: URL): { limit: number; offset: number } {
  const rawLimit = Number(url.searchParams.get("limit") ?? "25");
  const rawOffset = Number(url.searchParams.get("offset") ?? "0");
  const limit = Number.isFinite(rawLimit) && rawLimit >= 1 ? Math.min(100, Math.trunc(rawLimit)) : 25;
  const offset = Number.isFinite(rawOffset) && rawOffset >= 0 ? Math.trunc(rawOffset) : 0;
  return { limit, offset };
}

function asNonEmptyString(value: unknown, maxLen: number): string | null {
  if (typeof value !== "string") return null;
  const trimmed = value.trim();
  if (!trimmed || trimmed.length > maxLen) return null;
  return trimmed;
}

function asOptionalString(value: unknown, maxLen: number): string | undefined {
  if (typeof value !== "string") return undefined;
  const trimmed = value.trim();
  if (!trimmed || trimmed.length > maxLen) return undefined;
  return trimmed;
}
