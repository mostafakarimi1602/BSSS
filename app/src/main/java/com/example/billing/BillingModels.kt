package com.example.billing

import android.app.Activity
import android.util.Base64
import kotlinx.coroutines.flow.StateFlow
import java.security.KeyFactory
import java.security.spec.X509EncodedKeySpec

/**
 * Fixed non-consumable product identifier for BarnamehSaz itself.
 *
 * IMPORTANT: This represents entitlement for the BarnamehSaz builder app only.
 * It is completely separate from any generated user-app project's premium product ID.
 */
const val BARNAMEHSAZ_VIP_SKU = "BUY_VIP"
const val MYKET_ITEM_TYPE_INAPP = "inapp"
const val MYKET_STORE_SOURCE = "MYKET"
const val FREE_EXPORT_ALLOWANCE_COUNT = 1

data class BillingConfiguration(
    val publicKeyBase64: String,
    val productId: String = BARNAMEHSAZ_VIP_SKU,
    val debugMode: Boolean = false
) {
    /**
     * Strict validation: an empty, whitespace, placeholder, or syntactically invalid
     * Base64 RSA X.509 public key is NEVER treated as configured.
     */
    val isValidProductId: Boolean = productId == BARNAMEHSAZ_VIP_SKU

    val isValidPublicKey: Boolean = isValidRsaPublicKeyBase64(publicKeyBase64)

    val isConfigured: Boolean = isValidProductId && isValidPublicKey

    override fun toString(): String =
        "BillingConfiguration(productId=$productId, configured=$isConfigured, " +
            "publicKey=[REDACTED], debugMode=$debugMode)"

    companion object {
        fun isValidRsaPublicKeyBase64(encodedKey: String): Boolean {
            val cleaned = encodedKey.trim()
            if (cleaned.length < 64) return false
            if (cleaned.contains("YOUR_", ignoreCase = true) ||
                cleaned.contains("PLACEHOLDER", ignoreCase = true) ||
                cleaned.contains("FAKE", ignoreCase = true)
            ) {
                return false
            }
            return try {
                val decoded = Base64.decode(cleaned, Base64.DEFAULT)
                if (decoded.isEmpty()) return false
                val spec = X509EncodedKeySpec(decoded)
                val key = KeyFactory.getInstance("RSA").generatePublic(spec)
                key != null && key.algorithm.equals("RSA", ignoreCase = true)
            } catch (_: Throwable) {
                false
            }
        }
    }
}

enum class BillingConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    NOT_CONFIGURED,
    UNAVAILABLE
}

enum class BillingFailureReason {
    NOT_CONFIGURED,
    CONNECTION_FAILED,
    PRODUCT_UNAVAILABLE,
    CANCELLED,
    ALREADY_OWNED,
    INVALID_SKU,
    INVALID_SIGNATURE,
    INVALID_STATE,
    MALFORMED_DATA,
    NETWORK_OR_TIMEOUT,
    DUPLICATE_REQUEST,
    UNKNOWN
}

sealed interface BillingOperationResult<out T> {
    data class Success<T>(val data: T) : BillingOperationResult<T>
    data class Failure(
        val reason: BillingFailureReason,
        val responseCode: Int? = null,
        val debugMessage: String? = null
    ) : BillingOperationResult<Nothing>
}

data class BillingProductDetails(
    val sku: String,
    val title: String,
    val description: String,
    val price: String,
    val type: String
)

/**
 * Snapshot of a store purchase returned by Myket.
 * Sensitive fields (`token`, `originalJson`, `signature`) are redacted in `toString()`.
 */
data class BillingPurchaseRecord(
    val sku: String,
    val itemType: String,
    val orderId: String,
    val packageName: String,
    val purchaseTimeMillis: Long,
    val purchaseState: Int,
    val developerPayload: String,
    val originalJson: String,
    val signature: String,
    val token: String
) {
    override fun toString(): String =
        "BillingPurchaseRecord(sku=$sku, itemType=$itemType, purchaseState=$purchaseState, " +
            "orderId=${redactIdentifier(orderId)}, packageName=$packageName, " +
            "purchaseTimeMillis=$purchaseTimeMillis, token=[REDACTED], signature=[REDACTED])"
}

data class VerifiedVipPurchase(
    val sku: String,
    val orderId: String,
    val packageName: String,
    val purchaseTimeMillis: Long,
    val verifiedAtEpochMillis: Long,
    val storeSource: String = MYKET_STORE_SOURCE
) {
    override fun toString(): String =
        "VerifiedVipPurchase(sku=$sku, orderId=${redactIdentifier(orderId)}, " +
            "packageName=$packageName, storeSource=$storeSource)"
}

enum class EntitlementStatus {
    NOT_PURCHASED,
    VERIFIED_VIP,
    CHECKING,
    TEMPORARILY_UNAVAILABLE,
    RESTORE_REQUIRED
}

data class BarnamehSazEntitlement(
    val status: EntitlementStatus = EntitlementStatus.NOT_PURCHASED,
    val isVipActive: Boolean = false,
    val freeExportsUsed: Int = 0,
    val maxFreeExports: Int = FREE_EXPORT_ALLOWANCE_COUNT,
    val verifiedOrderIdRedacted: String? = null,
    val verifiedAtEpochMillis: Long? = null,
    val lastStoreCheckEpochMillis: Long? = null,
    val isOfflineCached: Boolean = false,
    val isServerVerified: Boolean = false,
    val entitlementIdRedacted: String? = null,
    val hasPendingVerification: Boolean = false
) {
    val freeExportsRemaining: Int
        get() = (maxFreeExports - freeExportsUsed).coerceAtLeast(0)

    val canExportApk: Boolean
        get() = isVipActive || freeExportsUsed < maxFreeExports

    val hasFreeExportRemaining: Boolean
        get() = !isVipActive && freeExportsUsed < maxFreeExports
}

sealed interface PurchaseState {
    data object Idle : PurchaseState
    data object Connecting : PurchaseState
    data object Checking : PurchaseState
    data object Purchasing : PurchaseState
    data class Verified(val orderIdRedacted: String?) : PurchaseState
    data class PendingVerification(val message: String) : PurchaseState
    data object Cancelled : PurchaseState
    data object ProductUnavailable : PurchaseState
    data object NotFound : PurchaseState
    data object NotConfigured : PurchaseState
    data class TemporarilyUnavailable(val message: String) : PurchaseState
    data class Error(val message: String) : PurchaseState
}

interface BillingGateway {
    val connectionState: StateFlow<BillingConnectionState>
    suspend fun connect(): BillingOperationResult<Unit>
    suspend fun queryProductDetails(sku: String): BillingOperationResult<BillingProductDetails?>
    suspend fun queryOwnedPurchase(sku: String): BillingOperationResult<BillingPurchaseRecord?>
    suspend fun launchPurchase(
        activity: Activity,
        sku: String,
        developerPayload: String
    ): BillingOperationResult<BillingPurchaseRecord>
    suspend fun queryProductDetailsBatch(
        inappSkus: List<String>,
        subsSkus: List<String> = emptyList()
    ): BillingOperationResult<Map<String, BillingProductDetails>> =
        BillingOperationResult.Failure(BillingFailureReason.UNKNOWN, debugMessage = "Not implemented")
    suspend fun queryOwnedPurchases(
        inappSkus: List<String>,
        subsSkus: List<String> = emptyList()
    ): BillingOperationResult<List<BillingPurchaseRecord>> =
        BillingOperationResult.Failure(BillingFailureReason.UNKNOWN, debugMessage = "Not implemented")
    suspend fun launchSubscriptionPurchase(
        activity: Activity,
        sku: String,
        developerPayload: String
    ): BillingOperationResult<BillingPurchaseRecord> =
        launchPurchase(activity, sku, developerPayload)
    suspend fun consumePurchase(
        record: BillingPurchaseRecord
    ): BillingOperationResult<Unit> =
        BillingOperationResult.Failure(BillingFailureReason.UNKNOWN, debugMessage = "Not implemented")
    fun release()
}

fun interface PurchaseSignatureVerifier {
    fun verifyPurchase(base64PublicKey: String, signedData: String, signature: String): Boolean
}

internal fun redactIdentifier(raw: String?): String {
    val cleaned = raw?.trim().orEmpty()
    if (cleaned.isEmpty()) return ""
    return if (cleaned.length <= 4) {
        "****"
    } else {
        "****${cleaned.takeLast(4)}"
    }
}
