package com.example.billing

import android.util.Base64
import org.json.JSONObject
import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

sealed interface EntitlementSignatureCheckResult {
    data class Valid(val payload: ServerEntitlementPayload) : EntitlementSignatureCheckResult
    data class Invalid(val reason: String) : EntitlementSignatureCheckResult
}

/**
 * Verifies server-issued permanent VIP entitlements offline using ECDSA P-256 (`SHA256withECDSA`).
 * Supports seamless signing-key rotation via `key_id` lookup in [trustedPublicKeys].
 * Rejects unsigned JSON, tampered payloads, unknown keys, wrong package/SKU, or non-active status.
 */
class ServerEntitlementVerifier(
    private val trustedPublicKeys: Map<String, String>,
    private val expectedPackageName: String,
    private val expectedProductId: String = BARNAMEHSAZ_VIP_SKU
) {
    fun verify(envelope: SignedEntitlementEnvelope?): EntitlementSignatureCheckResult {
        if (envelope == null) {
            return EntitlementSignatureCheckResult.Invalid("Missing entitlement envelope")
        }
        if (envelope.signatureAlgorithm != SERVER_SIGNATURE_ALGORITHM) {
            return EntitlementSignatureCheckResult.Invalid("Unsupported signature algorithm")
        }
        val keyId = envelope.keyId.trim()
        val spkiBase64 = trustedPublicKeys[keyId]?.trim()
        if (keyId.isEmpty() || spkiBase64.isNullOrEmpty()) {
            return EntitlementSignatureCheckResult.Invalid("Unknown entitlement signing key_id")
        }

        val publicKey = parseEcPublicKey(spkiBase64)
            ?: return EntitlementSignatureCheckResult.Invalid("Trusted public key is malformed")

        val signatureBytes = decodeBase64UrlStrict(envelope.signatureB64Url)
            ?: return EntitlementSignatureCheckResult.Invalid("Invalid base64url signature encoding")

        val signatureValid = try {
            val verifier = Signature.getInstance(JAVA_ECDSA_ALGORITHM)
            verifier.initVerify(publicKey)
            verifier.update(envelope.payloadB64.toByteArray(Charsets.UTF_8))
            verifier.verify(signatureBytes)
        } catch (_: Throwable) {
            false
        }

        if (!signatureValid) {
            return EntitlementSignatureCheckResult.Invalid("Server ECDSA signature verification failed")
        }

        val payloadBytes = decodeBase64UrlStrict(envelope.payloadB64)
            ?: return EntitlementSignatureCheckResult.Invalid("Invalid base64url payload encoding")

        val parsed = try {
            JSONObject(String(payloadBytes, Charsets.UTF_8))
        } catch (_: Throwable) {
            return EntitlementSignatureCheckResult.Invalid("Entitlement payload JSON malformed")
        }

        val schemaVersion = parsed.optInt("schema_version", -1)
        val entitlementId = parsed.optString("entitlement_id", "").trim()
        val packageName = parsed.optString("package_name", "").trim()
        val productId = parsed.optString("product_id", "").trim()
        val vipStatus = parsed.optString("vip_status", "").trim()
        val issuedAt = parsed.optString("issued_at", "").trim()
        val permanent = parsed.optBoolean("permanent", false)
        val payloadAlg = parsed.optString("signature_algorithm", "").trim()
        val payloadKeyId = parsed.optString("key_id", "").trim()

        if (schemaVersion != SERVER_ENTITLEMENT_SCHEMA_VERSION) {
            return EntitlementSignatureCheckResult.Invalid("Unsupported entitlement schema_version")
        }
        if (entitlementId.length < 8) {
            return EntitlementSignatureCheckResult.Invalid("Invalid entitlement_id")
        }
        if (packageName != expectedPackageName) {
            return EntitlementSignatureCheckResult.Invalid("Entitlement package_name mismatch")
        }
        if (productId != expectedProductId) {
            return EntitlementSignatureCheckResult.Invalid("Entitlement product_id mismatch")
        }
        if (vipStatus != "ACTIVE") {
            return EntitlementSignatureCheckResult.Invalid("Entitlement vip_status is not ACTIVE")
        }
        if (!permanent) {
            return EntitlementSignatureCheckResult.Invalid("Entitlement must be permanent")
        }
        if (payloadAlg != SERVER_SIGNATURE_ALGORITHM || payloadKeyId != keyId) {
            return EntitlementSignatureCheckResult.Invalid("Entitlement metadata mismatch with envelope")
        }
        if (issuedAt.isEmpty()) {
            return EntitlementSignatureCheckResult.Invalid("Missing issued_at timestamp")
        }

        return EntitlementSignatureCheckResult.Valid(
            ServerEntitlementPayload(
                schemaVersion = schemaVersion,
                entitlementId = entitlementId,
                packageName = packageName,
                productId = productId,
                vipStatus = vipStatus,
                issuedAt = issuedAt,
                permanent = permanent,
                signatureAlgorithm = payloadAlg,
                keyId = payloadKeyId
            )
        )
    }

    private fun parseEcPublicKey(base64Spki: String): PublicKey? {
        return try {
            val cleaned = base64Spki
                .replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replace("\\s+".toRegex(), "")
            val decoded = Base64.decode(cleaned, Base64.DEFAULT)
            KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(decoded))
        } catch (_: Throwable) {
            null
        }
    }

    private fun decodeBase64UrlStrict(input: String): ByteArray? {
        if (input.isEmpty()) return null
        return try {
            val decoded = Base64.decode(input, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            val reencoded = Base64.encodeToString(decoded, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            if (reencoded != input) null else decoded
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        private const val JAVA_ECDSA_ALGORITHM = "SHA256withECDSA"
    }
}
