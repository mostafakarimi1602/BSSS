import test from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { DatabaseSync } from "node:sqlite";
import { handleRequest } from "../src/index.ts";
import { bytesToBase64Url } from "../src/crypto.ts";

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const MIGRATION_0001 = fs.readFileSync(
  path.join(__dirname, "../migrations/0001_initial_schema.sql"),
  "utf8"
);
const MIGRATION_0002 = fs.readFileSync(
  path.join(__dirname, "../migrations/0002_coin_wallet_and_subscriptions.sql"),
  "utf8"
);
const MIGRATION_0003 = fs.readFileSync(
  path.join(__dirname, "../migrations/0003_phase1021_reliability.sql"),
  "utf8"
);

/**
 * Genuine SQLite-backed D1 adapter executing the actual 0001 + 0002 + 0003 SQL migration files!
 * Verifies real SQL syntax, CHECK constraints, UNIQUE indexes, foreign keys, and meta.changes atomicity.
 */
class SqliteD1Database {
  constructor() {
    this.sqlite = new DatabaseSync(":memory:");
    this.sqlite.exec("PRAGMA foreign_keys = ON;");
    this.sqlite.exec(MIGRATION_0001);
    this.sqlite.exec(MIGRATION_0002);
    this.sqlite.exec(MIGRATION_0003);
    this.failAll = false;
  }

  prepare(query) {
    const db = this;
    let params = [];
    const stmt = {
      _sql: query,
      bind(...values) {
        params = values;
        return stmt;
      },
      async first(colName) {
        if (db.failAll) throw new Error("Simulated D1 failure");
        const prepared = db.sqlite.prepare(query);
        const row = prepared.get(...params) ?? null;
        if (!row) return null;
        return colName ? row[colName] ?? null : { ...row };
      },
      async run() {
        if (db.failAll) throw new Error("Simulated D1 failure");
        const prepared = db.sqlite.prepare(query);
        const info = prepared.run(...params);
        return {
          success: true,
          meta: {
            changes: Number(info.changes ?? 0),
            last_row_id: Number(info.lastInsertRowid ?? 0),
          },
        };
      },
      async all() {
        if (db.failAll) throw new Error("Simulated D1 failure");
        const prepared = db.sqlite.prepare(query);
        const rows = prepared.all(...params).map((r) => ({ ...r }));
        return { results: rows };
      },
    };
    return stmt;
  }

  async batch(statements) {
    if (this.failAll) throw new Error("Simulated D1 batch failure");
    this.sqlite.exec("BEGIN");
    try {
      const results = [];
      for (const s of statements) {
        results.push(await s.run());
      }
      this.sqlite.exec("COMMIT");
      return results;
    } catch (err) {
      this.sqlite.exec("ROLLBACK");
      throw err;
    }
  }
}

async function generateTestCrypto() {
  const rsaPair = await crypto.subtle.generateKey(
    {
      name: "RSASSA-PKCS1-v1_5",
      modulusLength: 2048,
      publicExponent: new Uint8Array([1, 0, 1]),
      hash: "SHA-1",
    },
    true,
    ["sign", "verify"]
  );
  const rsaPubSpki = new Uint8Array(await crypto.subtle.exportKey("spki", rsaPair.publicKey));
  const myketPublicKey = Buffer.from(rsaPubSpki).toString("base64");

  const ecPair = await crypto.subtle.generateKey(
    { name: "ECDSA", namedCurve: "P-256" },
    true,
    ["sign", "verify"]
  );
  const ecPrivPkcs8 = new Uint8Array(await crypto.subtle.exportKey("pkcs8", ecPair.privateKey));
  const signingPrivateKey = Buffer.from(ecPrivPkcs8).toString("base64");

  return { rsaPrivateKey: rsaPair.privateKey, myketPublicKey, signingPrivateKey };
}

async function signReceipt(rsaPrivateKey, receiptObj) {
  const originalJson = JSON.stringify(receiptObj);
  const sig = new Uint8Array(
    await crypto.subtle.sign(
      { name: "RSASSA-PKCS1-v1_5" },
      rsaPrivateKey,
      new TextEncoder().encode(originalJson)
    )
  );
  return { originalJson, signature: Buffer.from(sig).toString("base64") };
}

function makeEnv(db, testCrypto, overrides = {}) {
  return {
    DB: db,
    APP_PACKAGE_NAME: "com.barnamehsaz.app",
    MYKET_PUBLIC_KEY: testCrypto.myketPublicKey,
    MYKET_REQUIRE_API_VERIFY: "false",
    ENTITLEMENT_SIGNING_KEY_ID: "bsz-test-01",
    ENTITLEMENT_SIGNING_PRIVATE_KEY: testCrypto.signingPrivateKey,
    RECOVERY_PEPPER: "test-pepper-secret-0123456789abcdef",
    RATE_LIMIT_MAX_SIGNUP_REQUESTS: "50",
    RATE_LIMIT_MAX_RECOVER_REQUESTS: "50",
    RATE_LIMIT_MAX_VERIFY_REQUESTS: "50",
    RATE_LIMIT_MAX_BUILD_REQUESTS: "50",
    RATE_LIMIT_MAX_WALLET_REQUESTS: "100",
    RATE_LIMIT_MAX_CHALLENGE_REQUESTS: "50",
    ...overrides,
  };
}

async function api(env, path, { method = "GET", body, token, ip = "203.0.113.10" } = {}) {
  const headers = { "CF-Connecting-IP": ip };
  if (token) headers.Authorization = `Bearer ${token}`;
  if (body !== undefined) headers["Content-Type"] = "application/json";
  const req = new Request(`https://wallet.example.com${path}`, {
    method,
    headers,
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  const res = await handleRequest(req, env);
  const json = await res.json();
  return { status: res.status, json, headers: res.headers };
}

async function createAccount(env, ip = "203.0.113.10") {
  const res = await api(env, "/v1/account/anonymous", { method: "POST", body: {}, ip });
  assert.equal(res.status, 201);
  assert.equal(res.json.ok, true);
  return res.json;
}

async function issueChallenge(env, token, productId) {
  const res = await api(env, "/v1/billing/challenge", {
    method: "POST",
    token,
    body: { product_id: productId },
  });
  assert.equal(res.status, 200);
  assert.equal(res.json.ok, true);
  return res.json;
}

function assertLedgerMatchesWallet(db, userId) {
  const wallet = db.sqlite.prepare("SELECT coin_balance, reserved_balance FROM wallets WHERE user_id = ?").get(userId);
  const sumRow = db.sqlite.prepare("SELECT COALESCE(SUM(amount), 0) AS total FROM coin_ledger WHERE user_id = ?").get(userId);
  const lastRow = db.sqlite
    .prepare("SELECT balance_after FROM coin_ledger WHERE user_id = ? ORDER BY id DESC LIMIT 1")
    .get(userId);
  assert.equal(Number(sumRow.total), wallet.coin_balance, "SUM(coin_ledger.amount) must equal wallets.coin_balance");
  assert.equal(lastRow.balance_after, wallet.coin_balance, "Latest ledger balance_after must equal wallets.coin_balance");
  assert.ok(wallet.coin_balance >= 0, "coin_balance must never be negative");
  assert.ok(wallet.reserved_balance >= 0, "reserved_balance must never be negative");
}

const cryptoFixture = await generateTestCrypto();

test("Migration 0001 + 0002 applies non-destructively and old Phase 10 VIP table never grants unlimited builds", async () => {
  const db = new SqliteD1Database();
  const env = makeEnv(db, cryptoFixture);

  // Insert a legacy Phase 10 permanent VIP row into vip_entitlements.
  db.sqlite
    .prepare(
      `INSERT INTO purchase_transactions (transaction_id, purchase_token_hash, product_id, package_name, purchase_state, purchase_time, verification_method, verification_status, created_at, updated_at)
       VALUES ('tx_legacy', 'hash_legacy', 'BUY_VIP', 'com.barnamehsaz.app', 0, 1000, 'rsa_signature', 'VERIFIED', '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')`
    )
    .run();
  db.sqlite
    .prepare(
      `INSERT INTO vip_entitlements (entitlement_id, transaction_id, product_id, package_name, status, issued_at, created_at, updated_at)
       VALUES ('ent_legacy', 'tx_legacy', 'BUY_VIP', 'com.barnamehsaz.app', 'ACTIVE', '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')`
    )
    .run();

  // Deprecated /v1/entitlement always returns inactive.
  const legacyRes = await api(env, "/v1/entitlement");
  assert.equal(legacyRes.status, 200);
  assert.equal(legacyRes.json.active, false);
  assert.equal(legacyRes.json.vip_status, "DEPRECATED_BY_WALLET_MODEL");
  assert.equal(legacyRes.json.permanent, false);
});

test("Anonymous account creation grants exactly 3 coins, unique recovery code once, and never exposes plaintext recovery code in D1", async () => {
  const db = new SqliteD1Database();
  const env = makeEnv(db, cryptoFixture);

  const acc = await createAccount(env);
  assert.match(acc.user_id, /^usr_/);
  assert.match(acc.auth_token, /^bsz_at_/);
  assert.match(acc.recovery_code, /^BSZ-[0-9A-Z]{4}-[0-9A-Z]{4}-[0-9A-Z]{4}-[0-9A-Z]{4}-[0-9A-Z]{4}$/);
  assert.equal(acc.coin_balance, 3);
  assert.equal(acc.initial_coins_granted, 3);

  // Verify raw recovery code and raw session token are NOT stored anywhere in D1.
  const userRow = db.sqlite.prepare("SELECT * FROM users WHERE id = ?").get(acc.user_id);
  assert.ok(userRow.recovery_code_hash.startsWith("pbkdf2_sha256$100000$"));
  assert.notEqual(userRow.recovery_code_hash, acc.recovery_code);
  assert.notEqual(userRow.recovery_lookup_hash, acc.recovery_code);

  const sessionRow = db.sqlite.prepare("SELECT * FROM auth_sessions WHERE user_id = ?").get(acc.user_id);
  assert.notEqual(sessionRow.token_hash, acc.auth_token);

  // GET /v1/account/me NEVER returns recovery_code.
  const me = await api(env, "/v1/account/me", { token: acc.auth_token });
  assert.equal(me.status, 200);
  assert.equal(me.json.coin_balance, 3);
  assert.equal("recovery_code" in me.json, false);

  // Security headers present.
  assert.equal(me.headers.get("Cache-Control"), "no-store");
  assert.equal(me.headers.get("X-Content-Type-Options"), "nosniff");
});

test("Account recovery succeeds with valid code, rotates/revokes old session token, and rejects invalid code identically", async () => {
  const db = new SqliteD1Database();
  const env = makeEnv(db, cryptoFixture);
  const acc = await createAccount(env);

  // Invalid recovery code returns generic 401.
  const bad1 = await api(env, "/v1/account/recover", {
    method: "POST",
    body: { recovery_code: "BSZ-0000-0000-0000-0000-0000" },
  });
  assert.equal(bad1.status, 401);
  assert.equal(bad1.json.error.code, "INVALID_RECOVERY_CODE");

  // Wrong user_id paired with valid code returns identical generic 401 (no existence leak).
  const bad2 = await api(env, "/v1/account/recover", {
    method: "POST",
    body: { recovery_code: acc.recovery_code, user_id: "usr_other_nonexistent" },
  });
  assert.equal(bad2.status, 401);
  assert.equal(bad2.json.error.message, bad1.json.error.message);

  // Valid recovery (lowercase + spaces normalized) issues fresh token & revokes old token.
  const recovered = await api(env, "/v1/account/recover", {
    method: "POST",
    body: { recovery_code: acc.recovery_code.toLowerCase().replace(/-/g, " ") },
  });
  assert.equal(recovered.status, 200);
  assert.equal(recovered.json.user_id, acc.user_id);
  assert.equal(recovered.json.coin_balance, 3);
  assert.notEqual(recovered.json.auth_token, acc.auth_token);
  assert.equal("recovery_code" in recovered.json, false);

  // Old token is now rejected with 401.
  const oldCheck = await api(env, "/v1/wallet", { token: acc.auth_token });
  assert.equal(oldCheck.status, 401);

  // New token works.
  const newCheck = await api(env, "/v1/wallet", { token: recovered.json.auth_token });
  assert.equal(newCheck.status, 200);
  assert.equal(newCheck.json.coin_balance, 3);
});

test("Protected endpoints reject missing/invalid auth and isolate wallet transactions per account", async () => {
  const db = new SqliteD1Database();
  const env = makeEnv(db, cryptoFixture);
  const accA = await createAccount(env, "203.0.113.1");
  const accB = await createAccount(env, "203.0.113.2");

  for (const [p, m] of [
    ["/v1/account/me", "GET"],
    ["/v1/wallet", "GET"],
    ["/v1/wallet/transactions", "GET"],
    ["/v1/billing/verify", "POST"],
    ["/v1/build/reserve", "POST"],
  ]) {
    const res = await api(env, p, { method: m, body: m === "POST" ? {} : undefined });
    assert.equal(res.status, 401, `${m} ${p} must require auth`);
  }

  const txA = await api(env, "/v1/wallet/transactions", { token: accA.auth_token });
  const txB = await api(env, "/v1/wallet/transactions", { token: accB.auth_token });
  assert.equal(txA.json.total, 1);
  assert.equal(txB.json.total, 1);
  assert.notEqual(txA.json.transactions[0].reference_id, txB.json.transactions[0].reference_id);
});

test("All four coin packs (BUY_COINS5/9/12/16) credit exact server-configured coins and ignore spoofed client amounts", async () => {
  const db = new SqliteD1Database();
  const env = makeEnv(db, cryptoFixture);
  const acc = await createAccount(env);

  let expectedBalance = 3;
  const cases = [
    ["BUY_COINS5", 5],
    ["BUY_COINS9", 9],
    ["BUY_COINS12", 12],
    ["BUY_COINS16", 16],
  ];

  for (const [sku, amount] of cases) {
    const ch = await api(env, "/v1/billing/challenge", {
      method: "POST",
      token: acc.auth_token,
      body: { product_id: sku },
    });
    assert.equal(ch.status, 200);
    const signed = await signReceipt(cryptoFixture.rsaPrivateKey, {
      packageName: "com.barnamehsaz.app",
      productId: sku,
      orderId: `ord_${sku}_001`,
      purchaseToken: `tok_${sku}_0123456789`,
      purchaseTime: Date.now(),
      purchaseState: 0,
      developerPayload: ch.json.challenge,
    });
    const res = await api(env, "/v1/billing/verify", {
      method: "POST",
      token: acc.auth_token,
      body: {
        original_json: signed.originalJson,
        signature: signed.signature,
        item_type: "inapp",
        coins: 999999, // Spoofed field MUST be ignored
        coin_balance: 999999,
      },
    });
    expectedBalance += amount;
    assert.equal(res.status, 200);
    assert.equal(res.json.coins_granted, amount);
    assert.equal(res.json.coin_balance, expectedBalance);
    assert.equal(res.json.safe_to_consume, true);
  }
  assert.equal(expectedBalance, 45);
});

test("Rejects BUY_VIP, invalid SKUs, tampered signatures, duplicate crediting, and cross-account purchase hijacking", async () => {
  const db = new SqliteD1Database();
  const env = makeEnv(db, cryptoFixture);
  const accA = await createAccount(env, "198.51.100.1");
  const accB = await createAccount(env, "198.51.100.2");

  // Generated-app BUY_VIP MUST be rejected by BarnamehSaz wallet endpoint.
  const vipReceipt = await signReceipt(cryptoFixture.rsaPrivateKey, {
    packageName: "com.barnamehsaz.app",
    productId: "BUY_VIP",
    orderId: "ord_vip",
    purchaseToken: "tok_vip_12345678",
    purchaseState: 0,
    purchaseTime: Date.now(),
  });
  const vipRes = await api(env, "/v1/billing/verify", {
    method: "POST",
    token: accA.auth_token,
    body: { original_json: vipReceipt.originalJson, signature: vipReceipt.signature, item_type: "inapp" },
  });
  assert.equal(vipRes.status, 400);
  assert.equal(vipRes.json.error.code, "INVALID_PRODUCT_ID");

  // Tampered RSA signature MUST fail 403.
  const chBad = await issueChallenge(env, accA.auth_token, "BUY_COINS5");
  const validSigned = await signReceipt(cryptoFixture.rsaPrivateKey, {
    packageName: "com.barnamehsaz.app",
    productId: "BUY_COINS5",
    orderId: "ord_dup_001",
    purchaseToken: "tok_dup_0123456789",
    purchaseState: 0,
    purchaseTime: Date.now(),
    developerPayload: chBad.challenge,
  });
  const badSig = await api(env, "/v1/billing/verify", {
    method: "POST",
    token: accA.auth_token,
    body: {
      original_json: validSigned.originalJson,
      signature: bytesToBase64Url(new Uint8Array(64).fill(9)),
      item_type: "inapp",
    },
  });
  assert.equal(badSig.status, 403);
  assert.equal(badSig.json.error.code, "INVALID_MYKET_SIGNATURE");

  // Valid first credit succeeds (+5 -> 8 coins).
  const first = await api(env, "/v1/billing/verify", {
    method: "POST",
    token: accA.auth_token,
    body: { original_json: validSigned.originalJson, signature: validSigned.signature, item_type: "inapp" },
  });
  assert.equal(first.status, 200);
  assert.equal(first.json.coin_balance, 8);
  assert.equal(first.json.already_processed, false);

  // Duplicate retry on SAME account is idempotent (balance stays 8).
  const dup = await api(env, "/v1/billing/verify", {
    method: "POST",
    token: accA.auth_token,
    body: { original_json: validSigned.originalJson, signature: validSigned.signature, item_type: "inapp" },
  });
  assert.equal(dup.status, 200);
  assert.equal(dup.json.coin_balance, 8);
  assert.equal(dup.json.already_processed, true);

  // Replaying same purchase on DIFFERENT account MUST fail 409.
  const steal = await api(env, "/v1/billing/verify", {
    method: "POST",
    token: accB.auth_token,
    body: { original_json: validSigned.originalJson, signature: validSigned.signature, item_type: "inapp" },
  });
  assert.equal(steal.status, 409);
  assert.equal(steal.json.error.code, "PURCHASE_ALREADY_OWNED_BY_OTHER_ACCOUNT");
});

test("BUY_MONTH rejects 'subs', grants exact 30 UTC days as 'inapp', stacks on new tx, restores without extending, and expires cleanly", async () => {
  const db = new SqliteD1Database();
  const env = makeEnv(db, cryptoFixture);
  const acc = await createAccount(env);

  const ch1 = await issueChallenge(env, acc.auth_token, "BUY_MONTH");
  const subSigned = await signReceipt(cryptoFixture.rsaPrivateKey, {
    packageName: "com.barnamehsaz.app",
    productId: "BUY_MONTH",
    orderId: "ord_month_1",
    purchaseToken: "tok_month_0123456789",
    purchaseState: 0,
    purchaseTime: Date.now(),
    developerPayload: ch1.challenge,
  });

  // BUY_MONTH with item_type="subs" MUST be rejected on BOTH verify and restore!
  const wrongVerify = await api(env, "/v1/billing/verify", {
    method: "POST",
    token: acc.auth_token,
    body: { original_json: subSigned.originalJson, signature: subSigned.signature, item_type: "subs" },
  });
  assert.equal(wrongVerify.status, 400);
  assert.equal(wrongVerify.json.error.code, "INVALID_ITEM_TYPE");

  const wrongRestore = await api(env, "/v1/billing/restore", {
    method: "POST",
    token: acc.auth_token,
    body: { original_json: subSigned.originalJson, signature: subSigned.signature, item_type: "subs" },
  });
  assert.equal(wrongRestore.status, 400);
  assert.equal(wrongRestore.json.error.code, "INVALID_ITEM_TYPE");

  // Receipt embedding type="subs" is also rejected.
  const embeddedSubs = await signReceipt(cryptoFixture.rsaPrivateKey, {
    packageName: "com.barnamehsaz.app",
    productId: "BUY_MONTH",
    orderId: "ord_month_subs_embed",
    purchaseToken: "tok_month_subs_embed_1",
    purchaseState: 0,
    purchaseTime: Date.now(),
    itemType: "subs",
    developerPayload: ch1.challenge,
  });
  const embeddedRes = await api(env, "/v1/billing/verify", {
    method: "POST",
    token: acc.auth_token,
    body: { original_json: embeddedSubs.originalJson, signature: embeddedSubs.signature, item_type: "inapp" },
  });
  assert.equal(embeddedRes.status, 400);
  assert.equal(embeddedRes.json.error.code, "INVALID_ITEM_TYPE");

  // Valid BUY_MONTH as `inapp` grants exactly 30 UTC days.
  const act = await api(env, "/v1/billing/verify", {
    method: "POST",
    token: acc.auth_token,
    body: { original_json: subSigned.originalJson, signature: subSigned.signature, item_type: "inapp" },
  });
  assert.equal(act.status, 200);
  assert.equal(act.json.subscription_status, "ACTIVE");
  assert.equal(act.json.unlimited_builds, true);
  assert.equal(act.json.item_type, "inapp");
  assert.equal(act.json.coin_balance, 3);
  const start1Ms = Date.parse(act.json.subscription_start);
  const end1Ms = Date.parse(act.json.subscription_end);
  assert.equal(end1Ms - start1Ms, 30 * 86_400_000);
  const end1 = act.json.subscription_end;

  // Repeated restore of the SAME transaction MUST NOT extend expiry.
  const restored = await api(env, "/v1/billing/restore", {
    method: "POST",
    token: acc.auth_token,
    body: { original_json: subSigned.originalJson, signature: subSigned.signature, item_type: "inapp" },
  });
  assert.equal(restored.status, 200);
  assert.equal(restored.json.subscription_end, end1);
  assert.equal(restored.json.already_processed, true);

  // Stacking policy (EXTEND_FROM_ACTIVE_END): a genuine NEW BUY_MONTH tx while active adds +30 UTC days to end1.
  const ch2 = await issueChallenge(env, acc.auth_token, "BUY_MONTH");
  const subSigned2 = await signReceipt(cryptoFixture.rsaPrivateKey, {
    packageName: "com.barnamehsaz.app",
    productId: "BUY_MONTH",
    orderId: "ord_month_2",
    purchaseToken: "tok_month_0987654321",
    purchaseState: 0,
    purchaseTime: Date.now(),
    developerPayload: ch2.challenge,
  });
  const stacked = await api(env, "/v1/billing/verify", {
    method: "POST",
    token: acc.auth_token,
    body: { original_json: subSigned2.originalJson, signature: subSigned2.signature, item_type: "inapp" },
  });
  assert.equal(stacked.status, 200);
  assert.equal(stacked.json.subscription_start, act.json.subscription_start);
  assert.equal(Date.parse(stacked.json.subscription_end) - end1Ms, 30 * 86_400_000);

  // Build under active subscription costs 0 coins.
  const resBuild = await api(env, "/v1/build/reserve", {
    method: "POST",
    token: acc.auth_token,
    body: { idempotency_key: "sub_build_001" },
  });
  assert.equal(resBuild.status, 200);
  assert.equal(resBuild.json.authorization_type, "SUBSCRIPTION");
  assert.equal(resBuild.json.cost_coins, 0);
  assert.equal(resBuild.json.coin_balance, 3);
  assert.ok(resBuild.json.build_authorization?.signature);

  // Force subscription expiry in D1 and confirm subsequent build uses 1 coin.
  db.sqlite
    .prepare("UPDATE user_subscriptions SET current_period_end = '2020-01-01T00:00:00.000Z' WHERE user_id = ?")
    .run(acc.user_id);

  const afterExpiry = await api(env, "/v1/build/reserve", {
    method: "POST",
    token: acc.auth_token,
    body: { idempotency_key: "coin_after_expiry_001" },
  });
  assert.equal(afterExpiry.status, 200);
  assert.equal(afterExpiry.json.authorization_type, "COIN");
  assert.equal(afterExpiry.json.cost_coins, 1);
  assert.equal(afterExpiry.json.coin_balance, 2);

  // Purchasing a NEW BUY_MONTH after expiry starts fresh from now + 30 UTC days (not from 2020).
  const ch3 = await issueChallenge(env, acc.auth_token, "BUY_MONTH");
  const subSigned3 = await signReceipt(cryptoFixture.rsaPrivateKey, {
    packageName: "com.barnamehsaz.app",
    productId: "BUY_MONTH",
    orderId: "ord_month_3",
    purchaseToken: "tok_month_after_exp_1",
    purchaseState: 0,
    purchaseTime: Date.now(),
    developerPayload: ch3.challenge,
  });
  const renewed = await api(env, "/v1/billing/verify", {
    method: "POST",
    token: acc.auth_token,
    body: { original_json: subSigned3.originalJson, signature: subSigned3.signature, item_type: "inapp" },
  });
  assert.equal(renewed.status, 200);
  assert.equal(renewed.json.subscription_status, "ACTIVE");
  assert.equal(Date.parse(renewed.json.subscription_end) - Date.parse(renewed.json.subscription_start), 30 * 86_400_000);
  assert.ok(Date.parse(renewed.json.subscription_start) > Date.parse("2025-01-01T00:00:00.000Z"));
});

test("Phase 10.2 Challenge security: requires auth, specific product_id, prevents user mismatch, product mismatch, expiry, reuse, and missing challenge on verify/restore", async () => {
  const db = new SqliteD1Database();
  const env = makeEnv(db, cryptoFixture);
  const accA = await createAccount(env, "203.0.113.21");
  const accB = await createAccount(env, "203.0.113.22");

  // Unauthenticated challenge request MUST fail 401.
  const noAuth = await api(env, "/v1/billing/challenge", { method: "POST", body: { product_id: "BUY_COINS5" } });
  assert.equal(noAuth.status, 401);

  // Missing/invalid product_id (including WALLET / ANY / BUY_VIP) MUST fail 400.
  for (const badBody of [{}, { product_id: "WALLET" }, { product_id: "ANY" }, { product_id: "BUY_VIP" }]) {
    const r = await api(env, "/v1/billing/challenge", { method: "POST", token: accA.auth_token, body: badBody });
    assert.equal(r.status, 400);
    assert.equal(r.json.error.code, "INVALID_PRODUCT_ID");
  }

  // Missing challenge on brand-new verify AND brand-new restore MUST fail 400 CHALLENGE_REQUIRED.
  const noChReceipt = await signReceipt(cryptoFixture.rsaPrivateKey, {
    packageName: "com.barnamehsaz.app",
    productId: "BUY_COINS5",
    orderId: "ord_noch_1",
    purchaseToken: "tok_noch_123456",
    purchaseState: 0,
    purchaseTime: Date.now(),
  });
  const noChVerify = await api(env, "/v1/billing/verify", {
    method: "POST",
    token: accA.auth_token,
    body: { original_json: noChReceipt.originalJson, signature: noChReceipt.signature, item_type: "inapp" },
  });
  assert.equal(noChVerify.status, 400);
  assert.equal(noChVerify.json.error.code, "CHALLENGE_REQUIRED");

  const noChRestore = await api(env, "/v1/billing/restore", {
    method: "POST",
    token: accA.auth_token,
    body: { original_json: noChReceipt.originalJson, signature: noChReceipt.signature, item_type: "inapp" },
  });
  assert.equal(noChRestore.status, 400);
  assert.equal(noChRestore.json.error.code, "CHALLENGE_REQUIRED");

  // User mismatch: challenge issued to accA used by accB MUST fail 409.
  const chA = await issueChallenge(env, accA.auth_token, "BUY_COINS5");
  const signedForA = await signReceipt(cryptoFixture.rsaPrivateKey, {
    packageName: "com.barnamehsaz.app",
    productId: "BUY_COINS5",
    orderId: "ord_user_mm",
    purchaseToken: "tok_user_mm_12345",
    purchaseState: 0,
    purchaseTime: Date.now(),
    developerPayload: chA.challenge,
  });
  const userMismatch = await api(env, "/v1/billing/verify", {
    method: "POST",
    token: accB.auth_token,
    body: { original_json: signedForA.originalJson, signature: signedForA.signature, item_type: "inapp" },
  });
  assert.equal(userMismatch.status, 409);
  assert.equal(userMismatch.json.error.code, "INVALID_CHALLENGE");

  // Product mismatch: challenge issued for BUY_COINS5 used for BUY_COINS9 MUST fail 409.
  const prodMismatchSigned = await signReceipt(cryptoFixture.rsaPrivateKey, {
    packageName: "com.barnamehsaz.app",
    productId: "BUY_COINS9",
    orderId: "ord_prod_mm",
    purchaseToken: "tok_prod_mm_12345",
    purchaseState: 0,
    purchaseTime: Date.now(),
    developerPayload: chA.challenge,
  });
  const prodMismatch = await api(env, "/v1/billing/verify", {
    method: "POST",
    token: accA.auth_token,
    body: { original_json: prodMismatchSigned.originalJson, signature: prodMismatchSigned.signature, item_type: "inapp" },
  });
  assert.equal(prodMismatch.status, 409);
  assert.equal(prodMismatch.json.error.code, "INVALID_CHALLENGE");

  // Expired challenge MUST fail 409.
  const chExp = await issueChallenge(env, accA.auth_token, "BUY_COINS5");
  const { sha256Hex } = await import("../src/crypto.ts");
  const chExpHash = await sha256Hex(chExp.challenge);
  db.sqlite
    .prepare("UPDATE wallet_challenges SET expires_at = '2020-01-01T00:00:00.000Z' WHERE challenge_hash = ?")
    .run(chExpHash);
  const expSigned = await signReceipt(cryptoFixture.rsaPrivateKey, {
    packageName: "com.barnamehsaz.app",
    productId: "BUY_COINS5",
    orderId: "ord_exp_ch",
    purchaseToken: "tok_exp_ch_12345",
    purchaseState: 0,
    purchaseTime: Date.now(),
    developerPayload: chExp.challenge,
  });
  const expRes = await api(env, "/v1/billing/verify", {
    method: "POST",
    token: accA.auth_token,
    body: { original_json: expSigned.originalJson, signature: expSigned.signature, item_type: "inapp" },
  });
  assert.equal(expRes.status, 409);
  assert.equal(expRes.json.error.code, "CHALLENGE_EXPIRED");

  // Valid fresh challenge succeeds once, then reusing it on a DIFFERENT transaction MUST fail 409.
  const chReuse = await issueChallenge(env, accA.auth_token, "BUY_COINS5");
  const okSigned = await signReceipt(cryptoFixture.rsaPrivateKey, {
    packageName: "com.barnamehsaz.app",
    productId: "BUY_COINS5",
    orderId: "ord_reuse_1",
    purchaseToken: "tok_reuse_1_12345",
    purchaseState: 0,
    purchaseTime: Date.now(),
    developerPayload: chReuse.challenge,
  });
  assert.equal(
    (await api(env, "/v1/billing/verify", {
      method: "POST",
      token: accA.auth_token,
      body: { original_json: okSigned.originalJson, signature: okSigned.signature, item_type: "inapp" },
    })).status,
    200
  );

  const reuseSigned = await signReceipt(cryptoFixture.rsaPrivateKey, {
    packageName: "com.barnamehsaz.app",
    productId: "BUY_COINS5",
    orderId: "ord_reuse_2",
    purchaseToken: "tok_reuse_2_12345",
    purchaseState: 0,
    purchaseTime: Date.now(),
    developerPayload: chReuse.challenge,
  });
  const reuseRes = await api(env, "/v1/billing/verify", {
    method: "POST",
    token: accA.auth_token,
    body: { original_json: reuseSigned.originalJson, signature: reuseSigned.signature, item_type: "inapp" },
  });
  assert.equal(reuseRes.status, 409);
  assert.equal(reuseRes.json.error.code, "INVALID_CHALLENGE");
});

test("Phase 10.2 Atomic rollback: mid-batch DB failure leaves zero orphan purchase, zero wallet/ledger drift, and unconsumed challenge; retry succeeds", async () => {
  const db = new SqliteD1Database();
  const env = makeEnv(db, cryptoFixture);
  const acc = await createAccount(env); // 3 coins
  const ch = await issueChallenge(env, acc.auth_token, "BUY_COINS12");
  const signed = await signReceipt(cryptoFixture.rsaPrivateKey, {
    packageName: "com.barnamehsaz.app",
    productId: "BUY_COINS12",
    orderId: "ord_rollback_1",
    purchaseToken: "tok_rollback_12345",
    purchaseState: 0,
    purchaseTime: Date.now(),
    developerPayload: ch.challenge,
  });

  // Inject failure specifically when inserting into coin_ledger inside the atomic batch!
  const origBatch = db.batch.bind(db);
  let failLedgerOnce = true;
  db.batch = async (stmts) => {
    if (failLedgerOnce) {
      failLedgerOnce = false;
      const wrapped = stmts.map((s) => {
        const origRun = s.run.bind(s);
        return {
          ...s,
          async run() {
            if (s._sql && s._sql.includes("INSERT INTO coin_ledger")) {
              throw new Error("Simulated mid-batch coin_ledger failure");
            }
            return origRun();
          },
        };
      });
      return origBatch(wrapped);
    }
    return origBatch(stmts);
  };

  const failRes = await api(env, "/v1/billing/verify", {
    method: "POST",
    token: acc.auth_token,
    body: { original_json: signed.originalJson, signature: signed.signature, item_type: "inapp" },
  });
  assert.equal(failRes.status, 500);
  assert.equal(failRes.json.error.code, "DATABASE_ERROR");

  // Confirm COMPLETE rollback: NO wallet_purchases row, balance still 3, ledger still 1 (INITIAL_GRANT), challenge STILL unused!
  assert.equal(db.sqlite.prepare("SELECT COUNT(*) AS c FROM wallet_purchases").get().c, 0);
  assert.equal(db.sqlite.prepare("SELECT coin_balance FROM wallets WHERE user_id = ?").get(acc.user_id).coin_balance, 3);
  assert.equal(db.sqlite.prepare("SELECT COUNT(*) AS c FROM coin_ledger WHERE user_id = ?").get(acc.user_id).c, 1);
  assert.equal(db.sqlite.prepare("SELECT used_at FROM wallet_challenges").get().used_at, null);

  // Now retry the exact same purchase cleanly -> MUST succeed and credit +12 = 15 coins!
  const okRes = await api(env, "/v1/billing/verify", {
    method: "POST",
    token: acc.auth_token,
    body: { original_json: signed.originalJson, signature: signed.signature, item_type: "inapp" },
  });
  assert.equal(okRes.status, 200);
  assert.equal(okRes.json.coin_balance, 15);
  assert.equal(okRes.json.safe_to_consume, true);
  assertLedgerMatchesWallet(db, acc.user_id);
});

test("Phase 10.2 Concurrency: duplicate verify and concurrent restore credit exactly once and share Myket S2S verification", async () => {
  const db = new SqliteD1Database();
  const s2sCalls = [];
  const env = makeEnv(db, cryptoFixture, {
    MYKET_ACCESS_TOKEN: "test_myket_access_tok",
    MYKET_REQUIRE_API_VERIFY: "true",
    __MYKET_FETCH: async (url, init) => {
      s2sCalls.push({ url: String(url), token: init.headers["X-Access-Token"] });
      return new Response(
        JSON.stringify({ purchaseState: 0, purchaseTime: 1760000000000, consumptionState: 0, developerPayload: "" }),
        { status: 200, headers: { "Content-Type": "application/json" } }
      );
    },
  });
  const acc = await createAccount(env); // 3 coins
  const ch = await issueChallenge(env, acc.auth_token, "BUY_COINS5");
  const signed = await signReceipt(cryptoFixture.rsaPrivateKey, {
    packageName: "com.barnamehsaz.app",
    productId: "BUY_COINS5",
    orderId: "ord_conc_verify",
    purchaseToken: "tok_conc_verify_12345",
    purchaseState: 0,
    purchaseTime: Date.now(),
    developerPayload: ch.challenge,
  });

  // Fire 3 concurrent verify requests + 2 concurrent restore requests for the exact same purchase!
  const responses = await Promise.all([
    api(env, "/v1/billing/verify", {
      method: "POST",
      token: acc.auth_token,
      body: { original_json: signed.originalJson, signature: signed.signature, item_type: "inapp" },
    }),
    api(env, "/v1/billing/verify", {
      method: "POST",
      token: acc.auth_token,
      body: { original_json: signed.originalJson, signature: signed.signature, item_type: "inapp" },
    }),
    api(env, "/v1/billing/restore", {
      method: "POST",
      token: acc.auth_token,
      body: { original_json: signed.originalJson, signature: signed.signature, item_type: "inapp" },
    }),
    api(env, "/v1/billing/restore", {
      method: "POST",
      token: acc.auth_token,
      body: { original_json: signed.originalJson, signature: signed.signature, item_type: "inapp" },
    }),
  ]);

  // Exactly 1 purchase row, balance incremented by +5 ONLY once (3 -> 8), ledger matches wallet!
  assert.ok(responses.some((r) => r.status === 200 && r.json.already_processed === false));
  for (const r of responses) {
    assert.ok([200, 409].includes(r.status), `unexpected status ${r.status}`);
  }
  assert.equal(db.sqlite.prepare("SELECT COUNT(*) AS c FROM wallet_purchases").get().c, 1);
  assertLedgerMatchesWallet(db, acc.user_id);
  assert.equal(db.sqlite.prepare("SELECT coin_balance FROM wallets WHERE user_id = ?").get(acc.user_id).coin_balance, 8);
  // Restore also executed official Myket S2S Partner API!
  assert.ok(s2sCalls.length >= 4);
  assert.ok(s2sCalls.every((c) => c.url.includes("/purchases/products/BUY_COINS5/verify")));

  // Reject restore when Myket S2S API rejects an unknown token!
  const chBad = await issueChallenge(env, acc.auth_token, "BUY_COINS5");
  const badS2sEnv = makeEnv(db, cryptoFixture, {
    MYKET_ACCESS_TOKEN: "test_myket_access_tok",
    MYKET_REQUIRE_API_VERIFY: "true",
    __MYKET_FETCH: async () => new Response("{}", { status: 404 }),
  });
  const badSigned = await signReceipt(cryptoFixture.rsaPrivateKey, {
    packageName: "com.barnamehsaz.app",
    productId: "BUY_COINS5",
    orderId: "ord_bad_s2s",
    purchaseToken: "tok_bad_s2s_12345",
    purchaseState: 0,
    purchaseTime: Date.now(),
    developerPayload: chBad.challenge,
  });
  const rejRestore = await api(badS2sEnv, "/v1/billing/restore", {
    method: "POST",
    token: acc.auth_token,
    body: { original_json: badSigned.originalJson, signature: badSigned.signature, item_type: "inapp" },
  });
  assert.equal(rejRestore.status, 403);
  assert.equal(rejRestore.json.error.code, "MYKET_API_REJECTED");
  assert.equal(db.sqlite.prepare("SELECT COUNT(*) AS c FROM wallet_purchases").get().c, 1);
});

test("APK build reservation enforces concurrency safety, idempotent complete/cancel, refund, expiry, and ledger consistency", async () => {
  const db = new SqliteD1Database();
  const env = makeEnv(db, cryptoFixture);
  const acc = await createAccount(env); // starts with 3 coins

  // Reserve 1st coin & complete.
  const r1 = await api(env, "/v1/build/reserve", {
    method: "POST",
    token: acc.auth_token,
    body: { idempotency_key: "bld_key_0001" },
  });
  assert.equal(r1.status, 200);
  assert.equal(r1.json.coin_balance, 2);
  assert.equal(r1.json.reserved_balance, 1);

  // Duplicate reserve with same idempotency_key MUST NOT reserve another coin.
  const r1Dup = await api(env, "/v1/build/reserve", {
    method: "POST",
    token: acc.auth_token,
    body: { idempotency_key: "bld_key_0001" },
  });
  assert.equal(r1Dup.status, 200);
  assert.equal(r1Dup.json.reservation_id, r1.json.reservation_id);
  assert.equal(r1Dup.json.coin_balance, 2);

  // Concurrent duplicate complete with DIFFERENT and SAME keys only decrements reserved_balance once.
  const [c1, c1Dup] = await Promise.all([
    api(env, "/v1/build/complete", {
      method: "POST",
      token: acc.auth_token,
      body: { reservation_id: r1.json.reservation_id, idempotency_key: "cmp_key_0001" },
    }),
    api(env, "/v1/build/complete", {
      method: "POST",
      token: acc.auth_token,
      body: { reservation_id: r1.json.reservation_id, idempotency_key: "cmp_key_0002" },
    }),
  ]);
  assert.equal(c1.status, 200);
  assert.equal(c1Dup.status, 200);
  assert.equal(db.sqlite.prepare("SELECT coin_balance, reserved_balance FROM wallets WHERE user_id = ?").get(acc.user_id).reserved_balance, 0);
  assert.equal(db.sqlite.prepare("SELECT coin_balance FROM wallets WHERE user_id = ?").get(acc.user_id).coin_balance, 2);

  // Reserve 2nd coin & concurrent duplicate cancel -> refunded EXACTLY once!
  const r2 = await api(env, "/v1/build/reserve", {
    method: "POST",
    token: acc.auth_token,
    body: { idempotency_key: "bld_key_0002" },
  });
  assert.equal(r2.json.coin_balance, 1);
  const [x2a, x2b] = await Promise.all([
    api(env, "/v1/build/cancel", {
      method: "POST",
      token: acc.auth_token,
      body: { reservation_id: r2.json.reservation_id, idempotency_key: "cxl_key_0001" },
    }),
    api(env, "/v1/build/cancel", {
      method: "POST",
      token: acc.auth_token,
      body: { reservation_id: r2.json.reservation_id, idempotency_key: "cxl_key_0002" },
    }),
  ]);
  assert.equal(x2a.status, 200);
  assert.equal(x2b.status, 200);
  assert.equal([x2a.json.refunded, x2b.json.refunded].filter(Boolean).length, 1);
  assert.equal(db.sqlite.prepare("SELECT coin_balance, reserved_balance FROM wallets WHERE user_id = ?").get(acc.user_id).coin_balance, 2);
  assert.equal(db.sqlite.prepare("SELECT reserved_balance FROM wallets WHERE user_id = ?").get(acc.user_id).reserved_balance, 0);

  // Stale expired reservation auto-refunds once and blocks subsequent complete with 409 RESERVATION_EXPIRED.
  const rExp = await api(env, "/v1/build/reserve", {
    method: "POST",
    token: acc.auth_token,
    body: { idempotency_key: "bld_key_expire" },
  });
  assert.equal(rExp.json.coin_balance, 1);
  db.sqlite
    .prepare("UPDATE build_reservations SET expires_at = '2020-01-01T00:00:00.000Z' WHERE reservation_id = ?")
    .run(rExp.json.reservation_id);
  const cmpExp = await api(env, "/v1/build/complete", {
    method: "POST",
    token: acc.auth_token,
    body: { reservation_id: rExp.json.reservation_id, idempotency_key: "cmp_key_expired" },
  });
  assert.equal(cmpExp.status, 409);
  assert.equal(cmpExp.json.error.code, "RESERVATION_EXPIRED");
  const wAfter = await api(env, "/v1/wallet", { token: acc.auth_token });
  assert.equal(wAfter.json.coin_balance, 2);
  assert.equal(wAfter.json.reserved_balance, 0);
  assertLedgerMatchesWallet(db, acc.user_id);

  // Concurrent reserve attempts with 2 coins left: exactly 2 succeed, 3rd returns 402 INSUFFICIENT_COINS.
  const [a, b, c] = await Promise.all([
    api(env, "/v1/build/reserve", { method: "POST", token: acc.auth_token, body: { idempotency_key: "conc_0001" } }),
    api(env, "/v1/build/reserve", { method: "POST", token: acc.auth_token, body: { idempotency_key: "conc_0002" } }),
    api(env, "/v1/build/reserve", { method: "POST", token: acc.auth_token, body: { idempotency_key: "conc_0003" } }),
  ]);
  const statuses = [a.status, b.status, c.status].sort();
  assert.deepEqual(statuses, [200, 200, 402]);
  assertLedgerMatchesWallet(db, acc.user_id);
});

test("Rate limiting and D1 failure handling fail closed cleanly", async () => {
  const db = new SqliteD1Database();
  const env = makeEnv(db, cryptoFixture, { RATE_LIMIT_MAX_RECOVER_REQUESTS: "2" });

  const ip = "192.0.2.99";
  assert.equal((await api(env, "/v1/account/recover", { method: "POST", ip, body: { recovery_code: "BSZ-1111-1111-1111-1111-1111" } })).status, 401);
  assert.equal((await api(env, "/v1/account/recover", { method: "POST", ip, body: { recovery_code: "BSZ-2222-2222-2222-2222-2222" } })).status, 401);
  const limited = await api(env, "/v1/account/recover", { method: "POST", ip, body: { recovery_code: "BSZ-3333-3333-3333-3333-3333" } });
  assert.equal(limited.status, 429);
  assert.equal(limited.json.error.code, "RATE_LIMITED");

  // Database outage fails closed with 500 DATABASE_ERROR.
  db.failAll = true;
  const dbErr = await api(env, "/v1/account/anonymous", { method: "POST", body: {}, ip: "192.0.2.50" });
  assert.equal(dbErr.status, 500);
  assert.equal(dbErr.json.error.code, "DATABASE_ERROR");
});

test("Phase 10.2.1 Migration 0003 upgrades populated 0001+0002 database without losing any rows", async () => {
  const sqlite = new DatabaseSync(":memory:");
  sqlite.exec("PRAGMA foreign_keys = ON;");
  sqlite.exec(MIGRATION_0001);
  sqlite.exec(MIGRATION_0002);

  // Seed existing user, wallet, and challenge before applying 0003.
  sqlite
    .prepare(
      `INSERT INTO users (id, created_at, updated_at, status, recovery_code_hash, recovery_lookup_hash, recovery_hash_version, account_version)
       VALUES ('usr_pre_0003', '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z', 'ACTIVE', 'hash_a', 'lookup_a', 1, 1)`
    )
    .run();
  sqlite
    .prepare(
      `INSERT INTO wallets (user_id, coin_balance, reserved_balance, created_at, updated_at)
       VALUES ('usr_pre_0003', 7, 0, '2026-01-01T00:00:00Z', '2026-01-01T00:00:00Z')`
    )
    .run();
  sqlite
    .prepare(
      `INSERT INTO wallet_challenges (challenge_hash, user_id, package_name, product_id, expires_at, used_at, created_at)
       VALUES ('ch_hash_old', 'usr_pre_0003', 'com.barnamehsaz.app', 'BUY_COINS5', '2027-01-01T00:00:00Z', NULL, '2026-01-01T00:00:00Z')`
    )
    .run();

  sqlite.exec(MIGRATION_0003);

  assert.equal(sqlite.prepare("SELECT coin_balance FROM wallets WHERE user_id = 'usr_pre_0003'").get().coin_balance, 7);
  const ch = sqlite.prepare("SELECT challenge_hash, bound_purchase_token_hash FROM wallet_challenges WHERE challenge_hash = 'ch_hash_old'").get();
  assert.equal(ch.challenge_hash, "ch_hash_old");
  assert.equal(ch.bound_purchase_token_hash, null);
});

test("Phase 10.2.1 Wallet-first refund atomicity: missing wallet, drifted reserved_balance, duplicate expiry, and cross-state conflicts fail closed", async () => {
  const db = new SqliteD1Database();
  const env = makeEnv(db, cryptoFixture);
  const { expireStaleReservationsForUser } = await import("../src/walletDb.ts");

  // 1. Missing wallet row during CANCEL must NOT mark reservation CANCELLED or insert ledger refund.
  const accCancel = await createAccount(env, "203.0.113.21");
  const rCancel = await api(env, "/v1/build/reserve", {
    method: "POST",
    token: accCancel.auth_token,
    body: { idempotency_key: "bld_miss_cancel_1" },
    ip: "203.0.113.21",
  });
  assert.equal(rCancel.status, 200);
  db.sqlite.prepare("DELETE FROM wallets WHERE user_id = ?").run(accCancel.user_id);

  const cancelFail = await api(env, "/v1/build/cancel", {
    method: "POST",
    token: accCancel.auth_token,
    body: { reservation_id: rCancel.json.reservation_id, idempotency_key: "cxl_miss_wallet_1" },
    ip: "203.0.113.21",
  });
  assert.equal(cancelFail.status, 500);
  assert.equal(cancelFail.json.error.code, "DATABASE_ERROR");
  assert.equal(
    db.sqlite.prepare("SELECT status FROM build_reservations WHERE reservation_id = ?").get(rCancel.json.reservation_id).status,
    "RESERVED"
  );
  assert.equal(
    db.sqlite.prepare("SELECT COUNT(*) AS c FROM coin_ledger WHERE user_id = ? AND transaction_type = 'BUILD_REFUND'").get(accCancel.user_id).c,
    0
  );

  // 2. Missing wallet row during EXPIRY must throw and NOT mark reservation EXPIRED.
  db.sqlite
    .prepare("UPDATE build_reservations SET expires_at = '2020-01-01T00:00:00.000Z' WHERE reservation_id = ?")
    .run(rCancel.json.reservation_id);
  await assert.rejects(
    () => expireStaleReservationsForUser(db, accCancel.user_id),
    /Wallet missing or reserved_balance inconsistent/
  );
  assert.equal(
    db.sqlite.prepare("SELECT status FROM build_reservations WHERE reservation_id = ?").get(rCancel.json.reservation_id).status,
    "RESERVED"
  );
  assert.equal(
    db.sqlite.prepare("SELECT COUNT(*) AS c FROM coin_ledger WHERE user_id = ? AND transaction_type = 'BUILD_REFUND'").get(accCancel.user_id).c,
    0
  );

  // 3. Missing wallet row during COMPLETE must NOT mark reservation COMPLETED.
  const accComp = await createAccount(env, "203.0.113.22");
  const rComp = await api(env, "/v1/build/reserve", {
    method: "POST",
    token: accComp.auth_token,
    body: { idempotency_key: "bld_miss_comp_1" },
    ip: "203.0.113.22",
  });
  db.sqlite.prepare("DELETE FROM wallets WHERE user_id = ?").run(accComp.user_id);
  const compFail = await api(env, "/v1/build/complete", {
    method: "POST",
    token: accComp.auth_token,
    body: { reservation_id: rComp.json.reservation_id, idempotency_key: "cmp_miss_wallet_1" },
    ip: "203.0.113.22",
  });
  assert.equal(compFail.status, 500);
  assert.equal(
    db.sqlite.prepare("SELECT status FROM build_reservations WHERE reservation_id = ?").get(rComp.json.reservation_id).status,
    "RESERVED"
  );

  // 4. Drifted reserved_balance = 0 during CANCEL must fail closed without marking CANCELLED.
  const accDrift = await createAccount(env, "203.0.113.23");
  const rDrift = await api(env, "/v1/build/reserve", {
    method: "POST",
    token: accDrift.auth_token,
    body: { idempotency_key: "bld_drift_cancel_1" },
    ip: "203.0.113.23",
  });
  db.sqlite.prepare("UPDATE wallets SET reserved_balance = 0 WHERE user_id = ?").run(accDrift.user_id);
  const driftRes = await api(env, "/v1/build/cancel", {
    method: "POST",
    token: accDrift.auth_token,
    body: { reservation_id: rDrift.json.reservation_id, idempotency_key: "cxl_drift_1" },
    ip: "203.0.113.23",
  });
  assert.equal(driftRes.status, 500);
  assert.equal(
    db.sqlite.prepare("SELECT status FROM build_reservations WHERE reservation_id = ?").get(rDrift.json.reservation_id).status,
    "RESERVED"
  );

  // 5. Duplicate expiry processing + cross-state conflicts (complete after cancel, cancel after complete).
  const accClean = await createAccount(env, "203.0.113.24"); // 3 coins
  const rExp = await api(env, "/v1/build/reserve", {
    method: "POST",
    token: accClean.auth_token,
    body: { idempotency_key: "bld_dup_exp_1" },
    ip: "203.0.113.24",
  });
  db.sqlite
    .prepare("UPDATE build_reservations SET expires_at = '2020-01-01T00:00:00.000Z' WHERE reservation_id = ?")
    .run(rExp.json.reservation_id);
  const expCount1 = await expireStaleReservationsForUser(db, accClean.user_id);
  const expCount2 = await expireStaleReservationsForUser(db, accClean.user_id);
  assert.equal(expCount1, 1);
  assert.equal(expCount2, 0);
  assert.equal(
    db.sqlite.prepare("SELECT COUNT(*) AS c FROM coin_ledger WHERE idempotency_key = ?").get(`refund:${rExp.json.reservation_id}`).c,
    1
  );

  // Cancel -> Complete conflict
  const rCxl = await api(env, "/v1/build/reserve", {
    method: "POST",
    token: accClean.auth_token,
    body: { idempotency_key: "bld_cxl_then_cmp" },
    ip: "203.0.113.24",
  });
  assert.equal(
    (await api(env, "/v1/build/cancel", {
      method: "POST",
      token: accClean.auth_token,
      body: { reservation_id: rCxl.json.reservation_id, idempotency_key: "cxl_before_cmp" },
      ip: "203.0.113.24",
    })).status,
    200
  );
  const cmpAfterCxl = await api(env, "/v1/build/complete", {
    method: "POST",
    token: accClean.auth_token,
    body: { reservation_id: rCxl.json.reservation_id, idempotency_key: "cmp_after_cxl" },
    ip: "203.0.113.24",
  });
  assert.equal(cmpAfterCxl.status, 409);
  assert.equal(cmpAfterCxl.json.error.code, "RESERVATION_STATE_CONFLICT");

  // Complete -> Cancel conflict
  const rOk = await api(env, "/v1/build/reserve", {
    method: "POST",
    token: accClean.auth_token,
    body: { idempotency_key: "bld_cmp_then_cxl" },
    ip: "203.0.113.24",
  });
  assert.equal(
    (await api(env, "/v1/build/complete", {
      method: "POST",
      token: accClean.auth_token,
      body: { reservation_id: rOk.json.reservation_id, idempotency_key: "cmp_before_cxl" },
      ip: "203.0.113.24",
    })).status,
    200
  );
  const cxlAfterCmp = await api(env, "/v1/build/cancel", {
    method: "POST",
    token: accClean.auth_token,
    body: { reservation_id: rOk.json.reservation_id, idempotency_key: "cxl_after_cmp" },
    ip: "203.0.113.24",
  });
  assert.equal(cxlAfterCmp.status, 409);
  assert.equal(cxlAfterCmp.json.error.code, "RESERVATION_STATE_CONFLICT");
  assertLedgerMatchesWallet(db, accClean.user_id);
  assert.equal(db.sqlite.prepare("SELECT reserved_balance FROM wallets WHERE user_id = ?").get(accClean.user_id).reserved_balance, 0);
  assert.equal(db.sqlite.prepare("SELECT coin_balance FROM wallets WHERE user_id = ?").get(accClean.user_id).coin_balance, 2);
});

test("Phase 10.2.1 Pending Myket purchase recovery with expired challenge enforces ownership, SKU, package, RSA, S2S, and purchase binding", async () => {
  const db = new SqliteD1Database();
  const { sha256Hex } = await import("../src/crypto.ts");
  let myketMode = "ok";
  const env = makeEnv(db, cryptoFixture, {
    ENVIRONMENT: "production",
    MYKET_REQUIRE_API_VERIFY: "true",
    MYKET_ACCESS_TOKEN: "prod_valid_secret_token_9876",
    __MYKET_FETCH: async () => {
      if (myketMode === "down") {
        return new Response("gateway error", { status: 503 });
      }
      return new Response(
        JSON.stringify({ purchaseState: 0, purchaseTime: 1765000000000, consumptionState: 0, developerPayload: "" }),
        { status: 200, headers: { "Content-Type": "application/json" } }
      );
    },
  });

  const accA = await createAccount(env, "203.0.113.31"); // 3 coins
  const accB = await createAccount(env, "203.0.113.32"); // 3 coins
  const chA = await issueChallenge(env, accA.auth_token, "BUY_COINS5");

  // Expire original challenge while offline.
  db.sqlite
    .prepare("UPDATE wallet_challenges SET expires_at = '2020-01-01T00:00:00.000Z' WHERE challenge_hash = ?")
    .run(await sha256Hex(chA.challenge));

  const signed = await signReceipt(cryptoFixture.rsaPrivateKey, {
    packageName: "com.barnamehsaz.app",
    productId: "BUY_COINS5",
    orderId: "ord_rec_001",
    purchaseToken: "tok_rec_001_secure",
    purchaseState: 0,
    purchaseTime: 1765000000000,
    developerPayload: chA.challenge,
  });

  // Initial verify reports CHALLENGE_EXPIRED.
  const firstVerify = await api(env, "/v1/billing/verify", {
    method: "POST",
    token: accA.auth_token,
    body: { original_json: signed.originalJson, signature: signed.signature, item_type: "inapp" },
  });
  assert.equal(firstVerify.status, 409);
  assert.equal(firstVerify.json.error.code, "CHALLENGE_EXPIRED");

  // Cross-account recovery by Account B MUST fail!
  const hijacked = await api(env, "/v1/billing/challenge/recovery", {
    method: "POST",
    token: accB.auth_token,
    body: { original_json: signed.originalJson, signature: signed.signature, item_type: "inapp" },
  });
  assert.equal(hijacked.status, 409);
  assert.equal(hijacked.json.error.code, "INVALID_CHALLENGE");

  // Invalid RSA signature MUST fail!
  const badSig = await api(env, "/v1/billing/challenge/recovery", {
    method: "POST",
    token: accA.auth_token,
    body: { original_json: signed.originalJson, signature: Buffer.from("forged").toString("base64"), item_type: "inapp" },
  });
  assert.equal(badSig.status, 403);
  assert.equal(badSig.json.error.code, "INVALID_MYKET_SIGNATURE");

  // Wrong package MUST fail!
  const badPkg = await signReceipt(cryptoFixture.rsaPrivateKey, {
    packageName: "com.other.evil",
    productId: "BUY_COINS5",
    orderId: "ord_bad_pkg",
    purchaseToken: "tok_bad_pkg_1234",
    purchaseState: 0,
    purchaseTime: 1765000000000,
    developerPayload: chA.challenge,
  });
  assert.equal(
    (await api(env, "/v1/billing/challenge/recovery", {
      method: "POST",
      token: accA.auth_token,
      body: { original_json: badPkg.originalJson, signature: badPkg.signature, item_type: "inapp" },
    })).status,
    400
  );

  // Myket API unavailable -> 503, original expired challenge remains intact for retry!
  myketMode = "down";
  const apiDown = await api(env, "/v1/billing/challenge/recovery", {
    method: "POST",
    token: accA.auth_token,
    body: { original_json: signed.originalJson, signature: signed.signature, item_type: "inapp" },
  });
  assert.equal(apiDown.status, 503);
  assert.equal(apiDown.json.error.code, "MYKET_API_UNAVAILABLE");

  // Receipt without a verifiable server-issued developerPayload -> 409 RECOVERY_OWNERSHIP_UNVERIFIABLE!
  myketMode = "ok";
  const unverifiedOrigin = await signReceipt(cryptoFixture.rsaPrivateKey, {
    packageName: "com.barnamehsaz.app",
    productId: "BUY_COINS5",
    orderId: "ord_no_dp",
    purchaseToken: "tok_no_dp_123456",
    purchaseState: 0,
    purchaseTime: 1765000000000,
    developerPayload: "client_fake_nonce_999",
  });
  const unvRes = await api(env, "/v1/billing/challenge/recovery", {
    method: "POST",
    token: accA.auth_token,
    body: { original_json: unverifiedOrigin.originalJson, signature: unverifiedOrigin.signature, item_type: "inapp" },
  });
  assert.equal(unvRes.status, 409);
  assert.equal(unvRes.json.error.code, "RECOVERY_OWNERSHIP_UNVERIFIABLE");

  // Legitimate recovery by Account A succeeds twice (simulating interrupted network retry rotating unused recovery challenge).
  const rec1 = await api(env, "/v1/billing/challenge/recovery", {
    method: "POST",
    token: accA.auth_token,
    body: { original_json: signed.originalJson, signature: signed.signature, item_type: "inapp" },
  });
  assert.equal(rec1.status, 200);
  assert.equal(rec1.json.recovery, true);
  assert.match(rec1.json.challenge, /^bsz_ch_/);

  const rec2 = await api(env, "/v1/billing/challenge/recovery", {
    method: "POST",
    token: accA.auth_token,
    body: { original_json: signed.originalJson, signature: signed.signature, item_type: "inapp" },
  });
  assert.equal(rec2.status, 200);
  assert.equal(rec2.json.recovery, true);
  assert.notEqual(rec2.json.challenge, rec1.json.challenge);

  // Recovery challenge CANNOT be abused on a different purchaseToken!
  const otherTx = await signReceipt(cryptoFixture.rsaPrivateKey, {
    packageName: "com.barnamehsaz.app",
    productId: "BUY_COINS5",
    orderId: "ord_other_tx",
    purchaseToken: "tok_other_tx_99999",
    purchaseState: 0,
    purchaseTime: 1765000000000,
    developerPayload: chA.challenge,
  });
  const wrongTxUse = await api(env, "/v1/billing/verify", {
    method: "POST",
    token: accA.auth_token,
    body: {
      original_json: otherTx.originalJson,
      signature: otherTx.signature,
      item_type: "inapp",
      challenge: rec2.json.challenge,
    },
  });
  assert.equal(wrongTxUse.status, 409);
  assert.equal(wrongTxUse.json.error.code, "INVALID_CHALLENGE");

  // Completing verify with fresh recovery challenge credits Account A atomically (+5 -> 8) and enables safe_to_consume!
  const recoveredVerify = await api(env, "/v1/billing/verify", {
    method: "POST",
    token: accA.auth_token,
    body: {
      original_json: signed.originalJson,
      signature: signed.signature,
      item_type: "inapp",
      challenge: rec2.json.challenge,
    },
  });
  assert.equal(recoveredVerify.status, 200);
  assert.equal(recoveredVerify.json.coin_balance, 8);
  assert.equal(recoveredVerify.json.safe_to_consume, true);
  assert.equal(recoveredVerify.json.verification_method, "rsa_and_myket_api");

  // Subsequent restore/recovery retry is idempotent (no double credit).
  const dupRestore = await api(env, "/v1/billing/restore", {
    method: "POST",
    token: accA.auth_token,
    body: { original_json: signed.originalJson, signature: signed.signature, item_type: "inapp" },
  });
  assert.equal(dupRestore.status, 200);
  assert.equal(dupRestore.json.already_processed, true);
  assert.equal(dupRestore.json.coin_balance, 8);
  assertLedgerMatchesWallet(db, accA.user_id);
});

test("Phase 10.2.1 Production Myket S2S verification fails closed when misconfigured and never leaks tokens", async () => {
  const db = new SqliteD1Database();
  const baseEnv = makeEnv(db, cryptoFixture);
  const acc = await createAccount(baseEnv, "203.0.113.41");
  const ch = await issueChallenge(baseEnv, acc.auth_token, "BUY_COINS5");
  const signed = await signReceipt(cryptoFixture.rsaPrivateKey, {
    packageName: "com.barnamehsaz.app",
    productId: "BUY_COINS5",
    orderId: "ord_prod_check",
    purchaseToken: "tok_prod_check_1234",
    purchaseState: 0,
    purchaseTime: Date.now(),
    developerPayload: ch.challenge,
  });

  // 1. Production with missing access token -> 503 SERVER_MISCONFIGURED.
  const prodNoToken = makeEnv(db, cryptoFixture, {
    ENVIRONMENT: "production",
    MYKET_REQUIRE_API_VERIFY: "true",
    MYKET_ACCESS_TOKEN: "",
  });
  const r1 = await api(prodNoToken, "/v1/billing/verify", {
    method: "POST",
    token: acc.auth_token,
    body: { original_json: signed.originalJson, signature: signed.signature, item_type: "inapp" },
  });
  assert.equal(r1.status, 503);
  assert.equal(r1.json.error.code, "SERVER_MISCONFIGURED");

  // 2. Production with MYKET_REQUIRE_API_VERIFY=false -> 503 SERVER_MISCONFIGURED (cannot downgrade to RSA-only!).
  const prodDisabledFlag = makeEnv(db, cryptoFixture, {
    ENVIRONMENT: "production",
    MYKET_REQUIRE_API_VERIFY: "false",
    MYKET_ACCESS_TOKEN: "prod_valid_secret_token_9876",
  });
  const r2 = await api(prodDisabledFlag, "/v1/billing/verify", {
    method: "POST",
    token: acc.auth_token,
    body: { original_json: signed.originalJson, signature: signed.signature, item_type: "inapp" },
  });
  assert.equal(r2.status, 503);
  assert.equal(r2.json.error.code, "SERVER_MISCONFIGURED");

  // 3. Production with placeholder token -> 503 SERVER_MISCONFIGURED.
  const prodPlaceholder = makeEnv(db, cryptoFixture, {
    ENVIRONMENT: "production",
    MYKET_REQUIRE_API_VERIFY: "true",
    MYKET_ACCESS_TOKEN: "YOUR_MYKET_ACCESS_TOKEN",
  });
  const r3 = await api(prodPlaceholder, "/v1/billing/verify", {
    method: "POST",
    token: acc.auth_token,
    body: { original_json: signed.originalJson, signature: signed.signature, item_type: "inapp" },
  });
  assert.equal(r3.status, 503);
  assert.equal(r3.json.error.code, "SERVER_MISCONFIGURED");

  // 4. Development environment explicitly permits RSA-only when MYKET_REQUIRE_API_VERIFY=false and token omitted.
  const devEnv = makeEnv(db, cryptoFixture, {
    ENVIRONMENT: "development",
    MYKET_REQUIRE_API_VERIFY: "false",
    MYKET_ACCESS_TOKEN: "",
  });
  const rDev = await api(devEnv, "/v1/billing/verify", {
    method: "POST",
    token: acc.auth_token,
    body: { original_json: signed.originalJson, signature: signed.signature, item_type: "inapp" },
  });
  assert.equal(rDev.status, 200);
  assert.equal(rDev.json.verification_method, "rsa_signature");

  // 5. Verify health endpoint never exposes secrets.
  const prodHealth = await api(prodDisabledFlag, "/v1/health");
  assert.equal(prodHealth.status, 200);
  assert.equal(prodHealth.json.api_version, "10.2.1");
  assert.equal(prodHealth.json.myket_s2s_required, true);
  assert.ok(!JSON.stringify(prodHealth.json).includes("prod_valid_secret_token_9876"));
});

test("Phase 10.2.1 Concurrent build reservations, duplicate complete/cancel, and invalid purchase token rejection", async () => {
  const db = new SqliteD1Database();
  const env = makeEnv(db, cryptoFixture);
  const acc = await createAccount(env, "203.0.113.51"); // starts with 3 coins

  // Spend 2 coins cleanly so exactly 1 coin remains.
  const rSeed1 = await api(env, "/v1/build/reserve", {
    method: "POST",
    token: acc.auth_token,
    body: { idempotency_key: "bld_seed_one" },
    ip: "203.0.113.51",
  });
  const rSeed2 = await api(env, "/v1/build/reserve", {
    method: "POST",
    token: acc.auth_token,
    body: { idempotency_key: "bld_seed_two" },
    ip: "203.0.113.51",
  });
  assert.equal(rSeed1.status, 200);
  assert.equal(rSeed2.status, 200);
  assert.equal(
    (await api(env, "/v1/build/complete", {
      method: "POST",
      token: acc.auth_token,
      body: { reservation_id: rSeed1.json.reservation_id, idempotency_key: `cmp_${rSeed1.json.reservation_id}` },
      ip: "203.0.113.51",
    })).status,
    200
  );
  // Duplicate completion MUST be idempotent and never debit a second time.
  const dupComplete = await api(env, "/v1/build/complete", {
    method: "POST",
    token: acc.auth_token,
    body: { reservation_id: rSeed1.json.reservation_id, idempotency_key: `cmp_${rSeed1.json.reservation_id}` },
    ip: "203.0.113.51",
  });
  assert.equal(dupComplete.status, 200);
  assert.equal(dupComplete.json.already_completed, true);

  // Cancel seed2 and retry cancel -> MUST refund exactly once.
  const cxl1 = await api(env, "/v1/build/cancel", {
    method: "POST",
    token: acc.auth_token,
    body: { reservation_id: rSeed2.json.reservation_id, idempotency_key: `cxl_${rSeed2.json.reservation_id}` },
    ip: "203.0.113.51",
  });
  const cxl2 = await api(env, "/v1/build/cancel", {
    method: "POST",
    token: acc.auth_token,
    body: { reservation_id: rSeed2.json.reservation_id, idempotency_key: `cxl_${rSeed2.json.reservation_id}` },
    ip: "203.0.113.51",
  });
  assert.equal(cxl1.status, 200);
  assert.equal(cxl1.json.refunded, true);
  assert.equal(cxl2.status, 200);
  assert.equal(cxl2.json.refunded, false);
  assert.equal(cxl2.json.already_cancelled, true);

  // Reduce wallet to exactly 1 coin with matching ledger entry, then fire 3 concurrent reservations.
  db.sqlite.prepare("UPDATE wallets SET coin_balance = 1, reserved_balance = 0 WHERE user_id = ?").run(acc.user_id);
  db.sqlite
    .prepare(
      `INSERT INTO coin_ledger (user_id, transaction_type, amount, balance_after, reference_id, idempotency_key, metadata_json, created_at)
       VALUES (?, 'ADMIN_ADJUSTMENT', -1, 1, 'test_trim', 'trim_one_coin', '{}', ?)`
    )
    .run(acc.user_id, new Date().toISOString());

  const concurrent = await Promise.all([
    api(env, "/v1/build/reserve", {
      method: "POST",
      token: acc.auth_token,
      body: { idempotency_key: "bld_race_a" },
      ip: "203.0.113.52",
    }),
    api(env, "/v1/build/reserve", {
      method: "POST",
      token: acc.auth_token,
      body: { idempotency_key: "bld_race_b" },
      ip: "203.0.113.53",
    }),
    api(env, "/v1/build/reserve", {
      method: "POST",
      token: acc.auth_token,
      body: { idempotency_key: "bld_race_c" },
      ip: "203.0.113.54",
    }),
  ]);
  const winners = concurrent.filter((r) => r.status === 200);
  const insufficient = concurrent.filter((r) => r.status === 402 && r.json.error.code === "INSUFFICIENT_COINS");
  assert.equal(winners.length, 1);
  assert.equal(insufficient.length, 2);

  const walletAfter = db.sqlite.prepare("SELECT coin_balance, reserved_balance FROM wallets WHERE user_id = ?").get(acc.user_id);
  assert.equal(walletAfter.coin_balance, 0);
  assert.equal(walletAfter.reserved_balance, 1);
  const activeReservations = db.sqlite
    .prepare("SELECT COUNT(*) AS cnt FROM build_reservations WHERE user_id = ? AND status = 'RESERVED'")
    .get(acc.user_id).cnt;
  assert.equal(activeReservations, 1);
  assertLedgerMatchesWallet(db, acc.user_id);

  // Invalid/too-short purchaseToken MUST be rejected cleanly with 400 VALIDATION_ERROR.
  const ch = await issueChallenge(env, acc.auth_token, "BUY_COINS5");
  const badTokenReceipt = await signReceipt(cryptoFixture.rsaPrivateKey, {
    packageName: "com.barnamehsaz.app",
    productId: "BUY_COINS5",
    orderId: "ord_bad_tok",
    purchaseToken: "abc",
    purchaseState: 0,
    purchaseTime: Date.now(),
    developerPayload: ch.challenge,
  });
  const badTokRes = await api(env, "/v1/billing/verify", {
    method: "POST",
    token: acc.auth_token,
    body: { original_json: badTokenReceipt.originalJson, signature: badTokenReceipt.signature, item_type: "inapp" },
    ip: "203.0.113.55",
  });
  assert.equal(badTokRes.status, 400);
  assert.equal(badTokRes.json.error.code, "VALIDATION_ERROR");

  // Also test invalid purchaseToken on recovery endpoint.
  const badTokRec = await api(env, "/v1/billing/challenge/recovery", {
    method: "POST",
    token: acc.auth_token,
    body: { original_json: badTokenReceipt.originalJson, signature: badTokenReceipt.signature, item_type: "inapp" },
    ip: "203.0.113.55",
  });
  assert.equal(badTokRec.status, 400);
  assert.equal(badTokRec.json.error.code, "VALIDATION_ERROR");
});

