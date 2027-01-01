#!/usr/bin/env node
/**
 * Generates a fresh ECDSA P-256 signing key pair for BarnamehSaz VIP entitlements.
 *
 * Usage:
 *   node scripts/generate-signing-keys.mjs bsz-vip-2026-01
 *
 * SECURITY:
 * - Store the PRIVATE key ONLY as a Cloudflare Worker secret (`ENTITLEMENT_SIGNING_PRIVATE_KEY`).
 * - Put ONLY the PUBLIC key map into Android `VIP_ENTITLEMENT_PUBLIC_KEYS_JSON` and Worker
 *   `ENTITLEMENT_SIGNING_PUBLIC_KEYS_JSON`.
 * - NEVER commit the private key output to Git.
 */

const keyId = process.argv[2] || `bsz-vip-${new Date().toISOString().slice(0, 10)}`;

const keyPair = await crypto.subtle.generateKey(
  { name: "ECDSA", namedCurve: "P-256" },
  true,
  ["sign", "verify"]
);

const pkcs8 = new Uint8Array(await crypto.subtle.exportKey("pkcs8", keyPair.privateKey));
const spki = new Uint8Array(await crypto.subtle.exportKey("spki", keyPair.publicKey));

const privateKeyBase64 = Buffer.from(pkcs8).toString("base64");
const publicKeyBase64 = Buffer.from(spki).toString("base64");
const publicKeysMapJson = JSON.stringify({ [keyId]: publicKeyBase64 });

console.log("=== BarnamehSaz ECDSA P-256 Entitlement Key Pair ===");
console.log("Key ID:", keyId);
console.log("");
console.log("[SERVER SECRET ONLY - DO NOT PUT IN ANDROID OR GIT]");
console.log("ENTITLEMENT_SIGNING_KEY_ID=" + keyId);
console.log("ENTITLEMENT_SIGNING_PRIVATE_KEY=" + privateKeyBase64);
console.log("");
console.log("[PUBLIC VERIFICATION KEY - SAFE FOR ANDROID BuildConfig & WORKER]");
console.log("ENTITLEMENT_SIGNING_PUBLIC_KEYS_JSON=" + publicKeysMapJson);
console.log("VIP_ENTITLEMENT_PUBLIC_KEYS_JSON=" + publicKeysMapJson);
console.log("");
console.log("Next step: run:");
console.log(`  npx wrangler secret put ENTITLEMENT_SIGNING_PRIVATE_KEY --env production`);
console.log(`  npx wrangler secret put ENTITLEMENT_SIGNING_PUBLIC_KEYS_JSON --env production`);
