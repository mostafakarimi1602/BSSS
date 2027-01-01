package com.example.billing

import org.json.JSONObject

const val SERVER_ENTITLEMENT_SCHEMA_VERSION = 1
const val SERVER_SIGNATURE_ALGORITHM = "ES256-DER"

/**
 * Public configuration for the Cloudflare Worker VIP verification backend.
 * Contains ONLY the HTTPS base URL and PUBLIC ECDSA P-256 verification keys.
 * NEVER holds any server private signing key or Myket access token.
 */
data class VipBackendConfig(
    val baseUrl: String,
    val trustedPublicKeys: Map<String, String>,
    val requireServerVerification: Boolean = true,
    val allowInsecureLocalhostForTests: Boolean = false
) {
    val normalizedBaseUrl: String = baseUrl.trim().trimEnd('/')

    val isValidBaseUrl: Boolean = run {
        if (normalizedBaseUrl.isBlank()) return@run false
        if (normalizedBaseUrl.contains("YOUR_", ignoreCase = true) ||
            normalizedBaseUrl.contains("REPLACE_WITH", ignoreCase = true)
        ) {
            return@run false
        }
        val isHttps = normalizedBaseUrl.startsWith("https://", ignoreCase = true)
        val isAllowedTestHttp = allowInsecureLocalhostForTests &&
            (normalizedBaseUrl.startsWith("http://127.0.0.1") ||
                normalizedBaseUrl.startsWith("http://localhost"))
        isHttps || isAllowedTestHttp
    }

    val isConfigured: Boolean = isValidBaseUrl && trustedPublicKeys.isNotEmpty()

    override fun toString(): String =
        "VipBackendConfig(url=${if (normalizedBaseUrl.isBlank()) "[UNSET]" else normalizedBaseUrl}, " +
            "keyCount=${trustedPublicKeys.size}, requireServerVerification=$requireServerVerification)"

    companion object {
        fun parseTrustedPublicKeysJson(rawJson: String?): Map<String, String> {
            val cleaned = rawJson?.trim().orEmpty()
            if (cleaned.isEmpty() || cleaned == "{}") return emptyMap()
            return try {
                val obj = JSONObject(cleaned)
                val out = LinkedHashMap<String, String>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val keyId = keys.next().trim()
                    val spki = obj.optString(keyId, "").trim()
                    if (keyId.isNotEmpty() &&
                        spki.length >= 64 &&
                        !spki.contains("REPLACE_WITH", ignoreCase = true) &&
                        !spki.contains("YOUR_", ignoreCase = true)
                    ) {
                        out[keyId] = spki
                    }
                }
                out
            } catch (_: Throwable) {
                emptyMap()
            }
        }
    }
}

/**
 * Raw server-issued entitlement envelope verified locally using ECDSA P-256 (`SHA256withECDSA`).
 */
data class SignedEntitlementEnvelope(
    val payloadB64: String,
    val signatureB64Url: String,
    val signatureAlgorithm: String,
    val keyId: String
) {
    fun toCompactToken(): String = "$keyId.$payloadB64.$signatureB64Url"

    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("payload_b64", payloadB64)
        put("signature", signatureB64Url)
        put("signature_algorithm", signatureAlgorithm)
        put("key_id", keyId)
    }

    override fun toString(): String =
        "SignedEntitlementEnvelope(keyId=$keyId, alg=$signatureAlgorithm, sig=[REDACTED])"

    companion object {
        fun fromJsonObject(obj: JSONObject): SignedEntitlementEnvelope? {
            val payloadB64 = obj.optString("payload_b64", "").trim()
            val signature = obj.optString("signature", "").trim()
            val alg = obj.optString("signature_algorithm", "").trim()
            val keyId = obj.optString("key_id", "").trim()
            if (payloadB64.isEmpty() || signature.isEmpty() || alg.isEmpty() || keyId.isEmpty()) {
                return null
            }
            return SignedEntitlementEnvelope(
                payloadB64 = payloadB64,
                signatureB64Url = signature,
                signatureAlgorithm = alg,
                keyId = keyId
            )
        }
    }
}

/**
 * Parsed, cryptographically verified payload inside [SignedEntitlementEnvelope].
 */
data class ServerEntitlementPayload(
    val schemaVersion: Int,
    val entitlementId: String,
    val packageName: String,
    val productId: String,
    val vipStatus: String,
    val issuedAt: String,
    val permanent: Boolean,
    val signatureAlgorithm: String,
    val keyId: String
)

/**
 * Encrypted locally when Myket payment succeeds while backend verification is temporarily unavailable.
 * Allows safe retry without charging the user again.
 */
data class PendingPurchaseVerification(
    val originalJson: String,
    val signature: String,
    val itemType: String,
    val packageName: String,
    val productId: String,
    val orderId: String,
    val challenge: String?,
    val createdAtEpochMillis: Long
) {
    override fun toString(): String =
        "PendingPurchaseVerification(sku=$productId, orderId=${redactIdentifier(orderId)}, receipt=[REDACTED])"
}

enum class ServerErrorCategory {
    NOT_CONFIGURED,
    NO_INTERNET,
    TIMEOUT,
    SERVER_UNAVAILABLE,
    RATE_LIMITED,
    INVALID_SIGNATURE,
    REJECTED_BY_SERVER,
    MALFORMED_RESPONSE,
    ENTITLEMENT_REVOKED,
    CHALLENGE_INVALID,
    UNKNOWN
}

sealed interface ServerApiResult<out T> {
    data class Success<T>(val data: T) : ServerApiResult<T>
    data class Failure(
        val category: ServerErrorCategory,
        val httpStatus: Int? = null,
        val errorCode: String? = null,
        val message: String? = null
    ) : ServerApiResult<Nothing>
}

data class ChallengeResponse(
    val challenge: String,
    val expiresAt: String
)

data class ServerVerifyResponse(
    val active: Boolean,
    val permanent: Boolean,
    val restored: Boolean,
    val verificationMethod: String,
    val envelope: SignedEntitlementEnvelope,
    val verifiedPayload: ServerEntitlementPayload
)

data class ServerEntitlementStatusResponse(
    val active: Boolean,
    val permanent: Boolean,
    val envelope: SignedEntitlementEnvelope? = null,
    val verifiedPayload: ServerEntitlementPayload? = null
)
