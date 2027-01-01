import { base64ToBytes, bytesToBase64Url, bytesToHex, constantTimeEqual, p1363ToDer, sha256Hex } from "./crypto.ts";
import { SIGNATURE_ALGORITHM } from "./types.ts";
import {
  RECOVERY_HASH_VERSION,
  RECOVERY_PBKDF2_ITERATIONS,
  type BuildAuthorizationPayload,
} from "./walletTypes.ts";

const encoder = new TextEncoder();

// Crockford-inspired unambiguous uppercase alphabet (32 symbols = 5 bits/char)
const RECOVERY_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
const RECOVERY_CHAR_COUNT = 20; // 100 bits of cryptographic entropy

/**
 * Generates a high-entropy random recovery code formatted as BSZ-XXXX-XXXX-XXXX-XXXX-XXXX.
 */
export function generateRecoveryCode(): string {
  const randomBytes = new Uint8Array(RECOVERY_CHAR_COUNT);
  crypto.getRandomValues(randomBytes);
  let raw = "";
  for (let i = 0; i < RECOVERY_CHAR_COUNT; i++) {
    raw += RECOVERY_ALPHABET[randomBytes[i] & 0x1f];
  }
  return `BSZ-${raw.slice(0, 4)}-${raw.slice(4, 8)}-${raw.slice(8, 12)}-${raw.slice(12, 16)}-${raw.slice(16, 20)}`;
}

/**
 * Normalizes a user-typed recovery code (strips spaces/hyphens, uppercases, normalizes O->0 / I,L->1).
 */
export function normalizeRecoveryCode(raw: string): string {
  const stripped = raw
    .trim()
    .toUpperCase()
    .replace(/[\s\-_]/g, "");
  const withoutPrefix = stripped.startsWith("BSZ") && stripped.length === 23
    ? stripped.slice(3)
    : stripped;
  return withoutPrefix.replace(/O/g, "0").replace(/[IL]/g, "1");
}

export function isValidRecoveryCodeFormat(raw: string): boolean {
  const normalized = normalizeRecoveryCode(raw);
  if (normalized.length !== RECOVERY_CHAR_COUNT) return false;
  for (let i = 0; i < normalized.length; i++) {
    if (!RECOVERY_ALPHABET.includes(normalized[i])) return false;
  }
  return true;
}

/**
 * Computes an indexed lookup digest for finding a candidate user row without storing raw codes.
 * Uses HMAC-SHA256 when a server-side pepper secret is configured, otherwise domain-separated SHA-256.
 * Always paired with constant-time PBKDF2-HMAC-SHA256 (100,000 iterations + random per-user salt) verification.
 */
export async function computeRecoveryLookupHash(
  rawCode: string,
  serverPepper?: string
): Promise<string> {
  const normalized = normalizeRecoveryCode(rawCode);
  const message = `bsz_recovery_lookup_v1|${normalized}`;
  const pepper = (serverPepper ?? "").trim();
  if (!pepper) {
    return sha256Hex(message);
  }
  const key = await crypto.subtle.importKey(
    "raw",
    encoder.encode(pepper) as BufferSource,
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign"]
  );
  const mac = await crypto.subtle.sign("HMAC", key, encoder.encode(message) as BufferSource);
  return bytesToHex(new Uint8Array(mac));
}

/**
 * Derives a password-resistant salted PBKDF2-HMAC-SHA256 hash of a recovery code.
 * Format: pbkdf2_sha256$<iterations>$<salt_b64url>$<hash_b64url>
 */
export async function hashRecoveryCode(
  rawCode: string,
  iterations: number = RECOVERY_PBKDF2_ITERATIONS
): Promise<{ hash: string; version: number }> {
  const normalized = normalizeRecoveryCode(rawCode);
  const salt = new Uint8Array(16);
  crypto.getRandomValues(salt);
  const derived = await derivePbkdf2Sha256(normalized, salt, iterations, 32);
  return {
    hash: `pbkdf2_sha256$${iterations}$${bytesToBase64Url(salt)}$${bytesToBase64Url(derived)}`,
    version: RECOVERY_HASH_VERSION,
  };
}

export async function verifyRecoveryCodeHash(
  rawCode: string,
  storedHash: string
): Promise<boolean> {
  try {
    const parts = storedHash.split("$");
    if (parts.length !== 4 || parts[0] !== "pbkdf2_sha256") return false;
    const iterations = Number(parts[1]);
    if (!Number.isInteger(iterations) || iterations < 10_000 || iterations > 500_000) return false;
    const salt = base64ToBytes(parts[2]);
    const expectedB64 = parts[3];
    if (salt.length < 16 || expectedB64.length < 32) return false;

    const normalized = normalizeRecoveryCode(rawCode);
    const derived = await derivePbkdf2Sha256(normalized, salt, iterations, 32);
    const actualB64 = bytesToBase64Url(derived);
    return constantTimeEqual(actualB64, expectedB64);
  } catch {
    return false;
  }
}

async function derivePbkdf2Sha256(
  secret: string,
  salt: Uint8Array,
  iterations: number,
  byteLength: number
): Promise<Uint8Array> {
  const baseKey = await crypto.subtle.importKey(
    "raw",
    encoder.encode(secret) as BufferSource,
    "PBKDF2",
    false,
    ["deriveBits"]
  );
  const bits = await crypto.subtle.deriveBits(
    {
      name: "PBKDF2",
      salt: salt as BufferSource,
      iterations,
      hash: "SHA-256",
    },
    baseKey,
    byteLength * 8
  );
  return new Uint8Array(bits);
}

/**
 * Generates a 256-bit random bearer session token. Only its SHA-256 hash is stored in D1.
 */
export function generateSessionToken(): string {
  const raw = new Uint8Array(32);
  crypto.getRandomValues(raw);
  return `bsz_at_${bytesToBase64Url(raw)}`;
}

export async function hashSessionToken(rawToken: string): Promise<string> {
  return sha256Hex(`bsz_session_v1|${rawToken.trim()}`);
}

export function generateOpaqueId(prefix: string, byteCount = 16): string {
  const raw = new Uint8Array(byteCount);
  crypto.getRandomValues(raw);
  return `${prefix}_${bytesToHex(raw)}`;
}

/**
 * Signs a short-lived single-use APK build authorization token using the Worker's ECDSA P-256 key.
 */
export async function signBuildAuthorization(params: {
  reservationId: string;
  userId: string;
  authorizationType: "COIN" | "SUBSCRIPTION";
  costCoins: 0 | 1;
  issuedAt: string;
  expiresAt: string;
  keyId: string;
  privateKeyPkcs8Base64: string;
}): Promise<{
  payload_b64: string;
  signature: string;
  signature_algorithm: typeof SIGNATURE_ALGORITHM;
  key_id: string;
  payload: BuildAuthorizationPayload;
}> {
  const payload: BuildAuthorizationPayload = {
    schema_version: 1,
    reservation_id: params.reservationId,
    user_id: params.userId,
    authorization_type: params.authorizationType,
    cost_coins: params.costCoins,
    issued_at: params.issuedAt,
    expires_at: params.expiresAt,
    signature_algorithm: SIGNATURE_ALGORITHM,
    key_id: params.keyId,
  };

  const payloadB64 = bytesToBase64Url(encoder.encode(JSON.stringify(payload)));
  const pkcs8Bytes = base64ToBytes(params.privateKeyPkcs8Base64);
  const privateKey = await crypto.subtle.importKey(
    "pkcs8",
    pkcs8Bytes as BufferSource,
    { name: "ECDSA", namedCurve: "P-256" },
    false,
    ["sign"]
  );
  const rawSig = new Uint8Array(
    await crypto.subtle.sign(
      { name: "ECDSA", hash: "SHA-256" },
      privateKey,
      encoder.encode(payloadB64) as BufferSource
    )
  );
  const derSig = p1363ToDer(rawSig);
  return {
    payload_b64: payloadB64,
    signature: bytesToBase64Url(derSig),
    signature_algorithm: SIGNATURE_ALGORITHM,
    key_id: params.keyId,
    payload,
  };
}
