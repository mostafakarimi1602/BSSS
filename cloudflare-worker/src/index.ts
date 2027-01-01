import { EXPECTED_PACKAGE_NAME, type Env } from "./types.ts";
import {
  handleAccountMe,
  handleBuildCancel,
  handleBuildComplete,
  handleBuildReserve,
  handleCreateAnonymousAccount,
  handleGetWallet,
  handleGetWalletTransactions,
  handleRecoverAccount,
  handleWalletChallenge,
  handleWalletPurchaseVerify,
  handleWalletRecoveryChallenge,
  handleWalletRestore,
  walletError,
  walletJson,
} from "./walletHandlers.ts";
import { ALL_WALLET_PRODUCT_IDS } from "./walletTypes.ts";

/**
 * BarnamehSaz Cloudflare Worker API (Phase 10.2 — Atomic Server-Side Coin Wallet & Monthly Subscription).
 *
 * All BarnamehSaz monetization uses the 5 `inapp` wallet/subscription SKUs:
 *   BUY_COINS5, BUY_COINS9, BUY_COINS12, BUY_COINS16, BUY_MONTH (30-day manual purchase, no auto-renew)
 *
 * The generated-app `BUY_VIP` product is completely separate and never processed as coins or subscription.
 * The legacy Phase 10 `/v1/entitlement` endpoint is safely deprecated and always reports inactive.
 */
export async function handleRequest(request: Request, env: Env): Promise<Response> {
  const url = new URL(request.url);
  const path = url.pathname.replace(/\/+$/, "") || "/";

  if (path === "/v1/health") {
    if (request.method !== "GET") {
      return walletError(405, "INVALID_METHOD", "Use GET for /v1/health.");
    }
    return walletJson({
      ok: true,
      service: "barnamehsaz-wallet-worker",
      api_version: "10.2.1",
      environment: (env.ENVIRONMENT || "unspecified").trim().toLowerCase(),
      myket_s2s_required:
        ["production", "prod"].includes((env.ENVIRONMENT || "").trim().toLowerCase()) ||
        (env.MYKET_REQUIRE_API_VERIFY || "").trim().toLowerCase() === "true",
      package_name: env.APP_PACKAGE_NAME || EXPECTED_PACKAGE_NAME,
      wallet_products: ALL_WALLET_PRODUCT_IDS,
      timestamp: new Date().toISOString(),
    });
  }

  // Anonymous Account & Recovery
  if (path === "/v1/account/anonymous") return handleCreateAnonymousAccount(request, env);
  if (path === "/v1/account/recover") return handleRecoverAccount(request, env);
  if (path === "/v1/account/me") return handleAccountMe(request, env);

  // Coin Wallet & Ledger
  if (path === "/v1/wallet") return handleGetWallet(request, env);
  if (path === "/v1/wallet/transactions") return handleGetWalletTransactions(request, env);

  // Myket Purchase Verification & Restore (BarnamehSaz SKUs only)
  if (path === "/v1/billing/challenge") return handleWalletChallenge(request, env);
  if (path === "/v1/billing/challenge/recovery") return handleWalletRecoveryChallenge(request, env);
  if (path === "/v1/billing/verify") return handleWalletPurchaseVerify(request, env);
  if (path === "/v1/billing/restore") return handleWalletRestore(request, env);

  // Reservation-based APK Build Authorization
  if (path === "/v1/build/reserve") return handleBuildReserve(request, env);
  if (path === "/v1/build/complete") return handleBuildComplete(request, env);
  if (path === "/v1/build/cancel") return handleBuildCancel(request, env);

  // Legacy Phase 10 VIP entitlement endpoint — safely deprecated so old VIP rows NEVER grant unlimited builds.
  if (path === "/v1/entitlement") {
    if (request.method !== "GET") {
      return walletError(405, "INVALID_METHOD", "Use GET for /v1/entitlement.");
    }
    return walletJson(
      {
        ok: true,
        active: false,
        vip_status: "DEPRECATED_BY_WALLET_MODEL",
        permanent: false,
        message: "BarnamehSaz now uses the server-side coin wallet and BUY_MONTH subscription model.",
      },
      200
    );
  }

  return walletError(404, "NOT_FOUND", "Endpoint not found.");
}

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    return handleRequest(request, env);
  },
};
