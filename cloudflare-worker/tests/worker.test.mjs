import test from "node:test";
import assert from "node:assert/strict";
import { handleRequest } from "../src/index.ts";
import { derToP1363, p1363ToDer } from "../src/crypto.ts";

/**
 * Legacy Phase 10 compatibility & core crypto/HTTP contract tests (updated for Phase 10.1 / 10.2).
 *
 * Phase 10.1 replaced the permanent VIP entitlement model with the server-side Coin Wallet & BUY_MONTH model.
 * Full wallet/billing/challenge/build-reservation suites run on real SQLite migrations in `tests/wallet.test.mjs`.
 */

function minimalEnv() {
  return {
    DB: {
      prepare() {
        return {
          bind() {
            return this;
          },
          async first() {
            return null;
          },
          async run() {
            return { success: true, meta: { changes: 0 } };
          },
          async all() {
            return { results: [] };
          },
        };
      },
      async batch() {
        return [];
      },
    },
    APP_PACKAGE_NAME: "com.barnamehsaz.app",
    MYKET_PUBLIC_KEY: "",
    MYKET_REQUIRE_API_VERIFY: "false",
    RATE_LIMIT_WINDOW_SECONDS: "60",
    RATE_LIMIT_MAX_VERIFY_REQUESTS: "20",
    RATE_LIMIT_MAX_WALLET_REQUESTS: "60",
    RATE_LIMIT_MAX_CHALLENGE_REQUESTS: "30",
  };
}

test("1. GET /v1/health returns Phase 10.2.1 wallet service metadata and excludes BUY_VIP", async () => {
  const res = await handleRequest(new Request("https://vip-api.example.com/v1/health"), minimalEnv());
  assert.equal(res.status, 200);
  assert.equal(res.headers.get("Cache-Control"), "no-store");
  assert.equal(res.headers.get("X-Content-Type-Options"), "nosniff");
  const json = await res.json();
  assert.equal(json.ok, true);
  assert.equal(json.service, "barnamehsaz-wallet-worker");
  assert.equal(json.api_version, "10.2.1");
  assert.equal(json.package_name, "com.barnamehsaz.app");
  assert.deepEqual(json.wallet_products, [
    "BUY_COINS5",
    "BUY_COINS9",
    "BUY_COINS12",
    "BUY_COINS16",
    "BUY_MONTH",
  ]);
  assert.equal(json.wallet_products.includes("BUY_VIP"), false);
});

test("2. Legacy GET /v1/entitlement is safely deprecated and always returns inactive", async () => {
  const res = await handleRequest(new Request("https://vip-api.example.com/v1/entitlement"), minimalEnv());
  assert.equal(res.status, 200);
  const json = await res.json();
  assert.equal(json.ok, true);
  assert.equal(json.active, false);
  assert.equal(json.permanent, false);
  assert.equal(json.vip_status, "DEPRECATED_BY_WALLET_MODEL");

  const wrongMethod = await handleRequest(
    new Request("https://vip-api.example.com/v1/entitlement", { method: "POST" }),
    minimalEnv()
  );
  assert.equal(wrongMethod.status, 405);
  assert.equal((await wrongMethod.json()).error.code, "INVALID_METHOD");
});

test("3. HTTP method guards and unknown routes fail cleanly with structured errors", async () => {
  const env = minimalEnv();

  const badHealth = await handleRequest(
    new Request("https://vip-api.example.com/v1/health", { method: "POST" }),
    env
  );
  assert.equal(badHealth.status, 405);

  const badVerify = await handleRequest(
    new Request("https://vip-api.example.com/v1/billing/verify", { method: "GET" }),
    env
  );
  assert.equal(badVerify.status, 405);

  const badChallenge = await handleRequest(
    new Request("https://vip-api.example.com/v1/billing/challenge", { method: "GET" }),
    env
  );
  assert.equal(badChallenge.status, 405);

  const notFound = await handleRequest(new Request("https://vip-api.example.com/v1/does-not-exist"), env);
  assert.equal(notFound.status, 404);
  assert.equal((await notFound.json()).error.code, "NOT_FOUND");
});

test("4. Protected Phase 10.2 billing challenge and wallet endpoints reject unauthenticated calls", async () => {
  const env = minimalEnv();
  for (const [path, method] of [
    ["/v1/billing/challenge", "POST"],
    ["/v1/billing/verify", "POST"],
    ["/v1/billing/restore", "POST"],
    ["/v1/wallet", "GET"],
    ["/v1/wallet/transactions", "GET"],
    ["/v1/build/reserve", "POST"],
    ["/v1/build/complete", "POST"],
    ["/v1/build/cancel", "POST"],
  ]) {
    const res = await handleRequest(new Request(`https://vip-api.example.com${path}`, { method }), env);
    assert.equal(res.status, 401, `${method} ${path} must require authentication`);
  }
});

test("5. DER <-> P1363 ECDSA signature conversion round-trips cleanly", () => {
  const raw = new Uint8Array(64);
  raw[0] = 0x80; // high bit set -> DER must prepend 0x00
  raw[31] = 0x42;
  raw[32] = 0x00; // leading zero -> DER trims
  raw[33] = 0x7f;
  raw[63] = 0x11;
  const der = p1363ToDer(raw);
  assert.equal(der[0], 0x30);
  const roundTrip = derToP1363(der);
  assert.deepEqual(roundTrip, raw);
});
