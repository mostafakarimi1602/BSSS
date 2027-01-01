package com.example.billing

import android.util.Base64
import org.json.JSONObject
import java.security.KeyFactory
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.time.Instant

sealed interface BuildAuthorizationVerificationResult {
    data class Valid(
        val reservationId: String,
        val userId: String,
        val authorizationType: String,
        val costCoins: Int,
        val expiresAt: String,
        val keyId: String
    ) : BuildAuthorizationVerificationResult

    data class Invalid(val reason: String) : BuildAuthorizationVerificationResult
}

/**
 * Verifies short-lived, single-use APK build authorization envelopes signed by the
 * Cloudflare Worker (`signBuildAuthorization` in `cloudflare-worker/src/security.ts`)
 * using ECDSA P-256 (`SHA256withECDSA`).
 *
 * Enforces strict fail-closed validation of signature, key_id, reservation_id, user_id,
 * authorization_type, cost_coins, and UTC expiration timestamp.
 */
class BuildAuthorizationVerifier(
    private val trustedPublicKeys: Map<String, String>,
    private val nowMillis: () -> Long = System::currentTimeMillis
) {
    val isConfigured: Boolean
        get() = trustedPublicKeys.isNotEmpty()

    fun verify(
        envelope: SignedBuildAuthorization?,
        expectedReservationId: String,
        expectedUserId: String,
        expectedAuthorizationType: String,
        expectedCostCoins: Int
    ): BuildAuthorizationVerificationResult {
        if (envelope == null) {
            return BuildAuthorizationVerificationResult.Invalid("Missing build_authorization envelope")
        }
        if (envelope.signatureAlgorithm != SERVER_SIGNATURE_ALGORITHM) {
            return BuildAuthorizationVerificationResult.Invalid("Unsupported signature algorithm")
        }
        val keyId = envelope.keyId.trim()
        val spkiBase64 = trustedPublicKeys[keyId]?.trim()
        if (keyId.isEmpty() || spkiBase64.isNullOrEmpty()) {
            return BuildAuthorizationVerificationResult.Invalid("Unknown build authorization signing key_id")
        }

        val publicKey = parseEcPublicKey(spkiBase64)
            ?: return BuildAuthorizationVerificationResult.Invalid("Trusted public key is malformed")

        val signatureBytes = decodeBase64UrlStrict(envelope.signatureB64Url)
            ?: return BuildAuthorizationVerificationResult.Invalid("Invalid base64url signature encoding")

        val signatureValid = try {
            val verifier = Signature.getInstance(JAVA_ECDSA_ALGORITHM)
            verifier.initVerify(publicKey)
            verifier.update(envelope.payloadB64.toByteArray(Charsets.UTF_8))
            verifier.verify(signatureBytes)
        } catch (_: Throwable) {
            false
        }

        if (!signatureValid) {
            return BuildAuthorizationVerificationResult.Invalid("Build authorization ECDSA signature verification failed")
        }

        val payloadBytes = decodeBase64UrlStrict(envelope.payloadB64)
            ?: return BuildAuthorizationVerificationResult.Invalid("Invalid base64url payload encoding")

        val parsed = try {
            JSONObject(String(payloadBytes, Charsets.UTF_8))
        } catch (_: Throwable) {
            return BuildAuthorizationVerificationResult.Invalid("Build authorization payload JSON malformed")
        }

        val schemaVersion = parsed.optInt("schema_version", -1)
        val reservationId = parsed.optString("reservation_id", "").trim()
        val userId = parsed.optString("user_id", "").trim()
        val authType = parsed.optString("authorization_type", "").trim()
        val costCoins = parsed.optInt("cost_coins", -1)
        val issuedAt = parsed.optString("issued_at", "").trim()
        val expiresAt = parsed.optString("expires_at", "").trim()
        val payloadAlg = parsed.optString("signature_algorithm", "").trim()
        val payloadKeyId = parsed.optString("key_id", "").trim()

        if (schemaVersion != 1) {
            return BuildAuthorizationVerificationResult.Invalid("Unsupported build authorization schema_version")
        }
        if (reservationId.isEmpty() || reservationId != expectedReservationId) {
            return BuildAuthorizationVerificationResult.Invalid("Build authorization reservation_id mismatch")
        }
        if (expectedUserId.isNotBlank() && userId != expectedUserId) {
            return BuildAuthorizationVerificationResult.Invalid("Build authorization user_id mismatch")
        }
        if (authType != "COIN" && authType != "SUBSCRIPTION") {
            return BuildAuthorizationVerificationResult.Invalid("Invalid build authorization_type")
        }
        if (authType != expectedAuthorizationType) {
            return BuildAuthorizationVerificationResult.Invalid("Build authorization type mismatch")
        }
        if (costCoins != expectedCostCoins || (costCoins != 0 && costCoins != 1)) {
            return BuildAuthorizationVerificationResult.Invalid("Build authorization cost_coins mismatch")
        }
        if (payloadAlg != SERVER_SIGNATURE_ALGORITHM || payloadKeyId != keyId) {
            return BuildAuthorizationVerificationResult.Invalid("Build authorization metadata mismatch with envelope")
        }
        if (issuedAt.isEmpty() || expiresAt.isEmpty()) {
            return BuildAuthorizationVerificationResult.Invalid("Missing build authorization timestamps")
        }
        val expiresEpochMillis = try {
            Instant.parse(expiresAt).toEpochMilli()
        } catch (_: Throwable) {
            return BuildAuthorizationVerificationResult.Invalid("Malformed expires_at timestamp")
        }
        if (expiresEpochMillis <= nowMillis()) {
            return BuildAuthorizationVerificationResult.Invalid("Build authorization expired")
        }

        return BuildAuthorizationVerificationResult.Valid(
            reservationId = reservationId,
            userId = userId,
            authorizationType = authType,
            costCoins = costCoins,
            expiresAt = expiresAt,
            keyId = payloadKeyId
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
