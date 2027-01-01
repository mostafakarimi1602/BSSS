import { EXPECTED_PACKAGE_NAME } from "./types.ts";
import { isWalletProductId } from "./walletTypes.ts";

export interface MyketApiVerifyResponse {
  ok: true;
  purchaseTime: number;
  purchaseState: number;
  consumptionState: number;
  developerPayload: string;
}

export interface MyketApiVerifyError {
  ok: false;
  reason: "REJECTED" | "UNAVAILABLE";
  httpStatus: number;
}

/**
 * Calls Myket's official documented server-to-server Partner Verification API:
 *   POST https://developer.myket.ir/api/partners/applications/{PACKAGE_NAME}/purchases/products/{SKU_ID}/verify
 *   Header: X-Access-Token: {MYKET_ACCESS_TOKEN}
 *   Body: { "tokenId": "{PURCHASE_TOKEN}" }
 *
 * NOTE: Myket's documented Partner API covers in-app products (`products/{sku}/verify`), which also matches
 * Myket's documented approach of defining 1-month access (`BUY_MONTH`) as a consumable `inapp` product
 * managed server-side. No undocumented Myket subscription REST endpoint is assumed here.
 *
 * Docs confirmed fields: purchaseState (0 = success, 1 = unsuccessful), purchaseTime,
 * consumptionState, developerPayload.
 * Never logs raw purchase tokens or access tokens.
 */
export async function verifyPurchaseWithMyketApi(params: {
  packageName: string;
  expectedPackageName?: string;
  productId: string;
  purchaseToken: string;
  accessToken: string;
  fetchImpl?: typeof fetch;
  timeoutMs?: number;
}): Promise<MyketApiVerifyResponse | MyketApiVerifyError> {
  const expectedPkg = (params.expectedPackageName || EXPECTED_PACKAGE_NAME).trim();
  if (params.packageName !== expectedPkg || !isWalletProductId(params.productId)) {
    return { ok: false, reason: "REJECTED", httpStatus: 400 };
  }
  const token = params.accessToken.trim();
  if (!token) {
    return { ok: false, reason: "UNAVAILABLE", httpStatus: 503 };
  }

  // SKU_ID is case-sensitive in Myket's documented Partner API.
  const url =
    `https://developer.myket.ir/api/partners/applications/` +
    `${encodeURIComponent(params.packageName)}/purchases/products/` +
    `${encodeURIComponent(params.productId)}/verify`;

  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), params.timeoutMs ?? 8000);
  const fetchFn = params.fetchImpl ?? fetch;

  try {
    const response = await fetchFn(url, {
      method: "POST",
      headers: {
        "Content-Type": "application/json",
        Accept: "application/json",
        "X-Access-Token": token,
      },
      body: JSON.stringify({ tokenId: params.purchaseToken }),
      signal: controller.signal,
    });

    if (response.status >= 500 || response.status === 429) {
      return { ok: false, reason: "UNAVAILABLE", httpStatus: response.status };
    }
    if (!response.ok) {
      return { ok: false, reason: "REJECTED", httpStatus: response.status };
    }

    let data: Record<string, unknown>;
    try {
      const parsed = (await response.json()) as unknown;
      if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
        return { ok: false, reason: "UNAVAILABLE", httpStatus: 502 };
      }
      data = parsed as Record<string, unknown>;
    } catch {
      return { ok: false, reason: "UNAVAILABLE", httpStatus: 502 };
    }

    const purchaseState = data.purchaseState;
    if (typeof purchaseState !== "number" || !Number.isInteger(purchaseState) || purchaseState !== 0) {
      return { ok: false, reason: "REJECTED", httpStatus: 403 };
    }

    return {
      ok: true,
      purchaseState,
      purchaseTime:
        typeof data.purchaseTime === "number" && Number.isFinite(data.purchaseTime)
          ? Math.trunc(data.purchaseTime)
          : 0,
      consumptionState:
        typeof data.consumptionState === "number" && Number.isInteger(data.consumptionState)
          ? data.consumptionState
          : 0,
      developerPayload: typeof data.developerPayload === "string" ? data.developerPayload : "",
    };
  } catch {
    return { ok: false, reason: "UNAVAILABLE", httpStatus: 504 };
  } finally {
    clearTimeout(timer);
  }
}
