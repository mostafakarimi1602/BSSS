import {
  EXPECTED_PACKAGE_NAME,
  EXPECTED_PRODUCT_ID,
  MAX_BODY_BYTES,
  type ErrorCode,
  type PurchaseVerificationInput,
} from "./types.ts";

export type ValidationResult<T> =
  | { ok: true; value: T }
  | { ok: false; status: number; code: ErrorCode; message: string };

export async function readBoundedJson(request: Request): Promise<ValidationResult<Record<string, unknown>>> {
  const contentLengthHeader = request.headers.get("content-length");
  if (contentLengthHeader) {
    const declared = Number(contentLengthHeader);
    if (!Number.isFinite(declared) || declared < 0 || declared > MAX_BODY_BYTES) {
      return {
        ok: false,
        status: 413,
        code: "BODY_TOO_LARGE",
        message: "Request body exceeds maximum allowed size.",
      };
    }
  }

  let text: string;
  try {
    const buffer = await request.arrayBuffer();
    if (buffer.byteLength === 0) {
      return { ok: false, status: 400, code: "MALFORMED_JSON", message: "Request body is empty." };
    }
    if (buffer.byteLength > MAX_BODY_BYTES) {
      return {
        ok: false,
        status: 413,
        code: "BODY_TOO_LARGE",
        message: "Request body exceeds maximum allowed size.",
      };
    }
    text = new TextDecoder().decode(buffer);
  } catch {
    return { ok: false, status: 400, code: "MALFORMED_JSON", message: "Unable to read request body." };
  }

  try {
    const parsed = JSON.parse(text) as unknown;
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
      return {
        ok: false,
        status: 400,
        code: "MALFORMED_JSON",
        message: "Request body must be a JSON object.",
      };
    }
    return { ok: true, value: parsed as Record<string, unknown> };
  } catch {
    return { ok: false, status: 400, code: "MALFORMED_JSON", message: "Invalid JSON syntax." };
  }
}

export function validatePurchaseRequest(
  body: Record<string, unknown>,
  expectedPackageName: string = EXPECTED_PACKAGE_NAME,
  expectedProductId: string = EXPECTED_PRODUCT_ID
): ValidationResult<PurchaseVerificationInput> {
  const originalJson = readString(body, "originalJson", 8192);
  const signature = readString(body, "signature", 2048);
  const itemType = typeof body.itemType === "string" ? body.itemType.trim() : "inapp";
  const challenge = typeof body.challenge === "string" ? body.challenge.trim().slice(0, 800) : undefined;

  if (!originalJson || !signature) {
    return {
      ok: false,
      status: 400,
      code: "VALIDATION_ERROR",
      message: "originalJson and signature are required.",
    };
  }

  if (itemType && itemType.toLowerCase() !== "inapp") {
    return {
      ok: false,
      status: 400,
      code: "INVALID_PRODUCT_ID",
      message: "Only non-consumable inapp purchases are supported.",
    };
  }

  let parsedReceipt: Record<string, unknown>;
  try {
    const raw = JSON.parse(originalJson) as unknown;
    if (!raw || typeof raw !== "object" || Array.isArray(raw)) {
      return {
        ok: false,
        status: 400,
        code: "MALFORMED_JSON",
        message: "originalJson must be a JSON object.",
      };
    }
    parsedReceipt = raw as Record<string, unknown>;
  } catch {
    return {
      ok: false,
      status: 400,
      code: "MALFORMED_JSON",
      message: "originalJson could not be parsed.",
    };
  }

  // Strictly read authoritative fields from the SIGNED originalJson receipt,
  // never trusting client-supplied overrides or any client `verified=true` flag.
  const receiptPackage = readString(parsedReceipt, "packageName", 200);
  const bodyPackage = typeof body.packageName === "string" ? body.packageName.trim() : "";
  if (receiptPackage !== expectedPackageName || (bodyPackage && bodyPackage !== expectedPackageName)) {
    return {
      ok: false,
      status: 400,
      code: "INVALID_PACKAGE_NAME",
      message: "Package name does not match expected application.",
    };
  }

  const receiptProductId = readString(parsedReceipt, "productId", 100);
  const bodyProductId = typeof body.productId === "string" ? body.productId.trim() : "";
  if (receiptProductId !== expectedProductId || (bodyProductId && bodyProductId !== expectedProductId)) {
    return {
      ok: false,
      status: 400,
      code: "INVALID_PRODUCT_ID",
      message: "Product ID does not match expected SKU.",
    };
  }

  const receiptState = parsedReceipt.purchaseState;
  if (typeof receiptState !== "number" || !Number.isInteger(receiptState) || receiptState !== 0) {
    return {
      ok: false,
      status: 400,
      code: "INVALID_PURCHASE_STATE",
      message: "Purchase state must be 0 (purchased).",
    };
  }

  const purchaseToken = readString(parsedReceipt, "purchaseToken", 1024);
  if (!purchaseToken || purchaseToken.length < 4) {
    return {
      ok: false,
      status: 400,
      code: "VALIDATION_ERROR",
      message: "Signed receipt is missing purchaseToken.",
    };
  }

  const orderId =
    typeof parsedReceipt.orderId === "string" ? parsedReceipt.orderId.trim().slice(0, 256) : "";
  const purchaseTimeRaw = parsedReceipt.purchaseTime;
  const purchaseTime =
    typeof purchaseTimeRaw === "number" && Number.isFinite(purchaseTimeRaw) && purchaseTimeRaw >= 0
      ? Math.trunc(purchaseTimeRaw)
      : 0;

  return {
    ok: true,
    value: {
      packageName: receiptPackage,
      productId: receiptProductId,
      itemType: "inapp",
      orderId,
      purchaseToken,
      purchaseTime,
      purchaseState: receiptState,
      originalJson,
      signature,
      challenge: challenge && challenge.length > 0 ? challenge : undefined,
    },
  };
}

function readString(obj: Record<string, unknown>, key: string, maxLen: number): string | null {
  const value = obj[key];
  if (typeof value !== "string") return null;
  const trimmed = value.trim();
  if (!trimmed || trimmed.length > maxLen) return null;
  return trimmed;
}
