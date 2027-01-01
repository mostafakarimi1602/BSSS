import {
  ENTITLEMENT_SCHEMA_VERSION,
  SIGNATURE_ALGORITHM,
  type SignedEntitlementEnvelope,
  type SignedEntitlementPayload,
} from "./types.ts";

const encoder = new TextEncoder();
const decoder = new TextDecoder();

export function base64ToBytes(b64: string): Uint8Array {
  const cleaned = b64
    .replace(/-----BEGIN [A-Z ]+-----/g, "")
    .replace(/-----END [A-Z ]+-----/g, "")
    .replace(/\s+/g, "")
    .replace(/-/g, "+")
    .replace(/_/g, "/");
  const padded = cleaned + "=".repeat((4 - (cleaned.length % 4)) % 4);
  const binary = atob(padded);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes;
}

export function bytesToBase64Url(bytes: Uint8Array): string {
  let binary = "";
  for (let i = 0; i < bytes.length; i++) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

export async function sha256Hex(input: string): Promise<string> {
  const digest = await crypto.subtle.digest("SHA-256", encoder.encode(input));
  return bytesToHex(new Uint8Array(digest));
}

export function bytesToHex(bytes: Uint8Array): string {
  let out = "";
  for (let i = 0; i < bytes.length; i++) {
    out += bytes[i].toString(16).padStart(2, "0");
  }
  return out;
}

export function randomHex(byteCount: number): string {
  const bytes = new Uint8Array(byteCount);
  crypto.getRandomValues(bytes);
  return bytesToHex(bytes);
}

export function constantTimeEqual(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) {
    diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return diff === 0;
}

/**
 * Converts WebCrypto ECDSA P-256 IEEE P1363 raw signature (64 bytes: r || s)
 * into ASN.1 DER sequence format expected by Java/Android `SHA256withECDSA`.
 */
export function p1363ToDer(raw: Uint8Array): Uint8Array {
  if (raw.length !== 64) {
    throw new Error(`Expected 64-byte P-256 raw signature, got ${raw.length}`);
  }
  const encodeInteger = (bytes: Uint8Array): Uint8Array => {
    let start = 0;
    while (start < bytes.length - 1 && bytes[start] === 0) start++;
    const slice = bytes.subarray(start);
    const needsLeadingZero = (slice[0] & 0x80) !== 0;
    const len = slice.length + (needsLeadingZero ? 1 : 0);
    const out = new Uint8Array(2 + len);
    out[0] = 0x02;
    out[1] = len;
    if (needsLeadingZero) {
      out[2] = 0x00;
      out.set(slice, 3);
    } else {
      out.set(slice, 2);
    }
    return out;
  };
  const rDer = encodeInteger(raw.subarray(0, 32));
  const sDer = encodeInteger(raw.subarray(32, 64));
  const seq = new Uint8Array(2 + rDer.length + sDer.length);
  seq[0] = 0x30;
  seq[1] = rDer.length + sDer.length;
  seq.set(rDer, 2);
  seq.set(sDer, 2 + rDer.length);
  return seq;
}

/**
 * Converts ASN.1 DER ECDSA P-256 signature back to IEEE P1363 (64 bytes: r || s)
 * for verification in Cloudflare Workers Web Crypto.
 */
export function derToP1363(der: Uint8Array): Uint8Array | null {
  try {
    if (der.length < 8 || der[0] !== 0x30) return null;
    let offset = 1;
    const seqLen = der[offset++];
    if (seqLen !== der.length - offset) return null;

    const readInt = (): Uint8Array | null => {
      if (offset + 2 > der.length || der[offset++] !== 0x02) return null;
      const len = der[offset++];
      if (len <= 0 || offset + len > der.length) return null;
      let val = der.subarray(offset, offset + len);
      offset += len;
      if (val.length > 33) return null;
      if (val.length === 33) {
        if (val[0] !== 0x00) return null;
        val = val.subarray(1);
      }
      const padded = new Uint8Array(32);
      padded.set(val, 32 - val.length);
      return padded;
    };

    const r = readInt();
    const s = readInt();
    if (!r || !s || offset !== der.length) return null;

    const raw = new Uint8Array(64);
    raw.set(r, 0);
    raw.set(s, 32);
    return raw;
  } catch {
    return null;
  }
}

/**
 * Verifies official Myket Billing RSA signature (`SHA1withRSA` / RSASSA-PKCS1-v1_5 + SHA-1)
 * matching `ir.myket.billingclient.util.Security.verifyPurchase`.
 */
export async function verifyMyketRsaSignature(
  base64PublicKey: string,
  signedData: string,
  signatureBase64: string
): Promise<boolean> {
  try {
    const cleanedKey = base64PublicKey.trim();
    const cleanedSig = signatureBase64.trim();
    if (cleanedKey.length < 64 || cleanedSig.length < 32 || signedData.length === 0) {
      return false;
    }
    const spkiBytes = base64ToBytes(cleanedKey);
    const sigBytes = base64ToBytes(cleanedSig);
    const cryptoKey = await crypto.subtle.importKey(
      "spki",
      spkiBytes as BufferSource,
      { name: "RSASSA-PKCS1-v1_5", hash: "SHA-1" },
      false,
      ["verify"]
    );
    return await crypto.subtle.verify(
      "RSASSA-PKCS1-v1_5",
      cryptoKey,
      sigBytes as BufferSource,
      encoder.encode(signedData) as BufferSource
    );
  } catch {
    return false;
  }
}

export async function signEntitlement(params: {
  entitlementId: string;
  packageName: string;
  productId: string;
  issuedAt: string;
  keyId: string;
  privateKeyPkcs8Base64: string;
}): Promise<SignedEntitlementEnvelope> {
  const payload: SignedEntitlementPayload = {
    schema_version: ENTITLEMENT_SCHEMA_VERSION,
    entitlement_id: params.entitlementId,
    package_name: params.packageName,
    product_id: params.productId,
    vip_status: "ACTIVE",
    issued_at: params.issuedAt,
    permanent: true,
    signature_algorithm: SIGNATURE_ALGORITHM,
    key_id: params.keyId,
  };

  // Canonical UTF-8 JSON bytes encoded as base64url prevent proxy whitespace/order tampering.
  const payloadBytes = encoder.encode(JSON.stringify(payload));
  const payloadB64 = bytesToBase64Url(payloadBytes);

  const pkcs8Bytes = base64ToBytes(params.privateKeyPkcs8Base64);
  const privateKey = await crypto.subtle.importKey(
    "pkcs8",
    pkcs8Bytes as BufferSource,
    { name: "ECDSA", namedCurve: "P-256" },
    false,
    ["sign"]
  );

  const rawSignature = new Uint8Array(
    await crypto.subtle.sign(
      { name: "ECDSA", hash: "SHA-256" },
      privateKey,
      encoder.encode(payloadB64) as BufferSource
    )
  );
  const derSignature = p1363ToDer(rawSignature);

  return {
    payload_b64: payloadB64,
    signature: bytesToBase64Url(derSignature),
    signature_algorithm: SIGNATURE_ALGORITHM,
    key_id: params.keyId,
    payload,
  };
}

export async function verifySignedEntitlementCompact(
  compactToken: string,
  trustedPublicKeys: Record<string, string>,
  expectedPackageName: string,
  expectedProductId: string
): Promise<SignedEntitlementPayload | null> {
  try {
    // Format: <key_id>.<payload_b64>.<signature_der_b64url>
    const parts = compactToken.trim().split(".");
    if (parts.length !== 3) return null;
    const [keyId, payloadB64, signatureB64Url] = parts;
    if (!keyId || !payloadB64 || !signatureB64Url) return null;

    const pubKeySpki = trustedPublicKeys[keyId];
    if (!pubKeySpki) return null;

    const derBytes = base64ToBytes(signatureB64Url);
    if (bytesToBase64Url(derBytes) !== signatureB64Url) return null;
    const rawSig = derToP1363(derBytes);
    if (!rawSig) return null;

    const publicKey = await crypto.subtle.importKey(
      "spki",
      base64ToBytes(pubKeySpki) as BufferSource,
      { name: "ECDSA", namedCurve: "P-256" },
      false,
      ["verify"]
    );

    const valid = await crypto.subtle.verify(
      { name: "ECDSA", hash: "SHA-256" },
      publicKey,
      rawSig as BufferSource,
      encoder.encode(payloadB64) as BufferSource
    );
    if (!valid) return null;

    const payloadJson = decoder.decode(base64ToBytes(payloadB64));
    const parsed = JSON.parse(payloadJson) as Partial<SignedEntitlementPayload>;
    if (
      parsed.schema_version !== ENTITLEMENT_SCHEMA_VERSION ||
      typeof parsed.entitlement_id !== "string" ||
      parsed.entitlement_id.length < 8 ||
      parsed.package_name !== expectedPackageName ||
      parsed.product_id !== expectedProductId ||
      parsed.vip_status !== "ACTIVE" ||
      parsed.permanent !== true ||
      parsed.signature_algorithm !== SIGNATURE_ALGORITHM ||
      parsed.key_id !== keyId ||
      typeof parsed.issued_at !== "string"
    ) {
      return null;
    }

    return parsed as SignedEntitlementPayload;
  } catch {
    return null;
  }
}

export function parseTrustedPublicKeysMap(rawJson?: string): Record<string, string> {
  if (!rawJson || !rawJson.trim()) return {};
  try {
    const parsed = JSON.parse(rawJson) as unknown;
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) return {};
    const out: Record<string, string> = {};
    for (const [key, value] of Object.entries(parsed as Record<string, unknown>)) {
      if (key.trim() && typeof value === "string" && value.trim().length > 32) {
        out[key.trim()] = value.trim();
      }
    }
    return out;
  } catch {
    return {};
  }
}

export function toCompactToken(envelope: SignedEntitlementEnvelope): string {
  return `${envelope.key_id}.${envelope.payload_b64}.${envelope.signature}`;
}
