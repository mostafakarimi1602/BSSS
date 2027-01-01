package com.example.billing

import org.json.JSONObject
import java.security.MessageDigest

/**
 * Isolated purchase verification layer separated from UI code.
 *
 * Validates:
 * 1. Valid Myket public RSA key configuration.
 * 2. Exact fixed SKU (`BUY_VIP`) and non-subscription type (`inapp`).
 * 3. Well-formed purchase JSON matching SKU and (when present) app package name.
 * 4. Purchase state == 0 (purchased; rejects cancelled/refunded).
 * 5. Optional developer payload nonce match for live purchases.
 * 6. Official RSA signature verification via [PurchaseSignatureVerifier].
 */
class MyketPurchaseVerifier(
    private val config: BillingConfiguration,
    private val signatureVerifier: PurchaseSignatureVerifier,
    private val expectedPackageName: String,
    private val clock: () -> Long = System::currentTimeMillis
) {
    fun verify(
        record: BillingPurchaseRecord,
        expectedPayload: String? = null
    ): BillingOperationResult<VerifiedVipPurchase> {
        if (!config.isConfigured) {
            return BillingOperationResult.Failure(
                reason = BillingFailureReason.NOT_CONFIGURED,
                debugMessage = "Billing public key or SKU is not configured"
            )
        }

        if (record.sku != BARNAMEHSAZ_VIP_SKU) {
            return BillingOperationResult.Failure(
                reason = BillingFailureReason.INVALID_SKU,
                debugMessage = "Unexpected SKU"
            )
        }

        if (record.itemType.isNotBlank() && !record.itemType.equals(MYKET_ITEM_TYPE_INAPP, ignoreCase = true)) {
            return BillingOperationResult.Failure(
                reason = BillingFailureReason.INVALID_SKU,
                debugMessage = "Unexpected item type"
            )
        }

        if (record.originalJson.isBlank() || record.signature.isBlank()) {
            return BillingOperationResult.Failure(
                reason = BillingFailureReason.MALFORMED_DATA,
                debugMessage = "Missing signed purchase payload or signature"
            )
        }

        val parsedJson = try {
            JSONObject(record.originalJson)
        } catch (_: Throwable) {
            return BillingOperationResult.Failure(
                reason = BillingFailureReason.MALFORMED_DATA,
                debugMessage = "Purchase JSON could not be parsed"
            )
        }

        val jsonSku = parsedJson.optString("productId", "")
        if (jsonSku != BARNAMEHSAZ_VIP_SKU) {
            return BillingOperationResult.Failure(
                reason = BillingFailureReason.INVALID_SKU,
                debugMessage = "Signed JSON productId mismatch"
            )
        }

        val jsonPackage = parsedJson.optString("packageName", "").trim()
        val effectivePackage = jsonPackage.ifBlank { record.packageName.trim() }
        if (expectedPackageName.isNotBlank()) {
            if (effectivePackage.isBlank() || effectivePackage != expectedPackageName) {
                return BillingOperationResult.Failure(
                    reason = BillingFailureReason.MALFORMED_DATA,
                    debugMessage = "Package name missing or mismatch"
                )
            }
            if (record.packageName.isNotBlank() && record.packageName.trim() != expectedPackageName) {
                return BillingOperationResult.Failure(
                    reason = BillingFailureReason.MALFORMED_DATA,
                    debugMessage = "Record package name mismatch"
                )
            }
        }

        // Google IAB v3 / Myket purchaseState: 0 = purchased, 1 = canceled, 2 = refunded
        val jsonPurchaseState = parsedJson.optInt("purchaseState", record.purchaseState)
        if (record.purchaseState != 0 || jsonPurchaseState != 0) {
            return BillingOperationResult.Failure(
                reason = BillingFailureReason.INVALID_STATE,
                debugMessage = "Purchase state is not purchased ($jsonPurchaseState)"
            )
        }

        if (!expectedPayload.isNullOrBlank()) {
            val actualPayload = parsedJson.optString("developerPayload", record.developerPayload)
            if (actualPayload != expectedPayload) {
                return BillingOperationResult.Failure(
                    reason = BillingFailureReason.INVALID_SIGNATURE,
                    debugMessage = "Developer payload nonce mismatch"
                )
            }
        }

        val signatureValid = try {
            signatureVerifier.verifyPurchase(
                base64PublicKey = config.publicKeyBase64.trim(),
                signedData = record.originalJson,
                signature = record.signature
            )
        } catch (_: Throwable) {
            false
        }

        if (!signatureValid) {
            return BillingOperationResult.Failure(
                reason = BillingFailureReason.INVALID_SIGNATURE,
                debugMessage = "RSA signature verification failed"
            )
        }

        val orderId = parsedJson.optString("orderId", record.orderId).trim()
        val purchaseTime = parsedJson.optLong("purchaseTime", record.purchaseTimeMillis)
        val verifiedPackage = jsonPackage.ifBlank { expectedPackageName }

        return BillingOperationResult.Success(
            VerifiedVipPurchase(
                sku = BARNAMEHSAZ_VIP_SKU,
                orderId = orderId,
                packageName = verifiedPackage,
                purchaseTimeMillis = purchaseTime,
                verifiedAtEpochMillis = clock(),
                storeSource = MYKET_STORE_SOURCE
            )
        )
    }

    /**
     * Generates a non-reversible SHA-256 fingerprint for duplicate callback protection
     * without holding raw tokens/signatures in memory collections.
     */
    fun fingerprint(record: BillingPurchaseRecord): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = "${record.originalJson}|${record.signature}".toByteArray(Charsets.UTF_8)
        return digest.digest(input).joinToString("") { "%02x".format(it) }
    }
}
