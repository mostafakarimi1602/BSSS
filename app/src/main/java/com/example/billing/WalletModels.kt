package com.example.billing

/**
 * Exact Persian error string required when BarnamehSaz cannot reach the backend.
 */
const val MSG_OFFLINE_ERROR = "خطا در اتصال به اینترنت"

/**
 * Clear Persian explanation when APK build authorization is attempted while offline.
 */
const val MSG_BUILD_OFFLINE_ERROR =
    "خطا در اتصال به اینترنت — برای دریافت مجوز ساخت APK و بررسی موجودی کیف پول به اینترنت نیاز است."

const val MYKET_ITEM_TYPE_SUBS = "subs"

/**
 * Official BarnamehSaz wallet and subscription SKUs (Phase 10.1).
 *
 * IMPORTANT: The generated-app `BUY_VIP` product is completely separate and MUST NEVER appear here.
 * No prices are hardcoded — real localized prices are fetched directly from Myket.
 */
enum class BarnamehSazProduct(
    val sku: String,
    val coinAmount: Int,
    val isSubscription: Boolean,
    val titleFa: String,
    val descriptionFa: String
) {
    COINS_5(
        sku = "BUY_COINS5",
        coinAmount = 5,
        isSubscription = false,
        titleFa = "بسته ۵ سکه",
        descriptionFa = "مناسب برای ساخت ۵ فایل APK"
    ),
    COINS_9(
        sku = "BUY_COINS9",
        coinAmount = 9,
        isSubscription = false,
        titleFa = "بسته ۹ سکه",
        descriptionFa = "مناسب برای ساخت ۹ فایل APK"
    ),
    COINS_12(
        sku = "BUY_COINS12",
        coinAmount = 12,
        isSubscription = false,
        titleFa = "بسته ۱۲ سکه",
        descriptionFa = "مناسب برای ساخت ۱۲ فایل APK"
    ),
    COINS_16(
        sku = "BUY_COINS16",
        coinAmount = 16,
        isSubscription = false,
        titleFa = "بسته ۱۶ سکه",
        descriptionFa = "بیشترین بسته سکه برای ساخت ۱۶ فایل APK"
    ),
    MONTHLY_SUBSCRIPTION(
        sku = "BUY_MONTH",
        coinAmount = 0,
        isSubscription = true,
        titleFa = "اشتراک ماهانه ساخت نامحدود",
        descriptionFa = "ساخت نامحدود APK به مدت ۳۰ روز (خرید دستی، بدون تمدید خودکار)"
    );

    companion object {
        val coinPacks: List<BarnamehSazProduct> = listOf(COINS_5, COINS_9, COINS_12, COINS_16)
        val allSkus: List<String> = entries.map { it.sku }
        val coinSkus: List<String> = coinPacks.map { it.sku }
        fun fromSku(sku: String): BarnamehSazProduct? = entries.firstOrNull { it.sku == sku }
    }
}

enum class SubscriptionStatus {
    NONE,
    ACTIVE,
    EXPIRED,
    REVOKED;

    companion object {
        fun fromServer(raw: String?): SubscriptionStatus = when (raw?.trim()?.uppercase()) {
            "ACTIVE" -> ACTIVE
            "EXPIRED" -> EXPIRED
            "REVOKED" -> REVOKED
            else -> NONE
        }
    }
}

data class WalletAccountInfo(
    val userId: String = "",
    val coinBalance: Int = 0,
    val reservedBalance: Int = 0,
    val subscriptionStatus: SubscriptionStatus = SubscriptionStatus.NONE,
    val subscriptionStart: String? = null,
    val subscriptionEnd: String? = null,
    val unlimitedBuilds: Boolean = false,
    val accountCreationDate: String? = null,
    val updatedAt: String? = null,
    val isBalanceCachedOffline: Boolean = false
) {
    val hasActiveSubscription: Boolean
        get() = !isBalanceCachedOffline && unlimitedBuilds && subscriptionStatus == SubscriptionStatus.ACTIVE

    val hasCachedActiveSubscription: Boolean
        get() = unlimitedBuilds && subscriptionStatus == SubscriptionStatus.ACTIVE

    val canStartBuild: Boolean
        get() = !isBalanceCachedOffline && (hasActiveSubscription || coinBalance >= 1)

    val redactedUserId: String
        get() = if (userId.length <= 8) userId else "${userId.take(6)}...${userId.takeLast(4)}"
}

data class CoinLedgerEntry(
    val id: Long,
    val transactionType: String,
    val amount: Int,
    val balanceAfter: Int,
    val referenceId: String,
    val createdAt: String,
    val productId: String? = null
) {
    val labelFa: String
        get() = when (transactionType) {
            "INITIAL_GRANT" -> "هدیه اولیه ایجاد حساب"
            "PURCHASE" -> when (productId) {
                "BUY_COINS5" -> "خرید بسته ۵ سکه"
                "BUY_COINS9" -> "خرید بسته ۹ سکه"
                "BUY_COINS12" -> "خرید بسته ۱۲ سکه"
                "BUY_COINS16" -> "خرید بسته ۱۶ سکه"
                else -> "خرید سکه"
            }
            "BUILD_RESERVATION" -> "رزرو برای ساخت APK"
            "BUILD_REFUND" -> "بازگشت سکه (لغو یا خطای ساخت)"
            "ADMIN_ADJUSTMENT" -> "اصلاح موجودی"
            else -> "تراکنش کیف پول"
        }
}

data class WalletTransactionsPage(
    val total: Int,
    val limit: Int,
    val offset: Int,
    val entries: List<CoinLedgerEntry>
)

data class AnonymousAccountCreationResult(
    val account: WalletAccountInfo,
    val authToken: String,
    val sessionExpiresAt: String,
    val recoveryCode: String
) {
    override fun toString(): String =
        "AnonymousAccountCreationResult(userId=${account.redactedUserId}, authToken=[REDACTED], recoveryCode=[REDACTED])"
}

data class AccountRecoveryResult(
    val account: WalletAccountInfo,
    val authToken: String,
    val sessionExpiresAt: String
) {
    override fun toString(): String =
        "AccountRecoveryResult(userId=${account.redactedUserId}, authToken=[REDACTED])"
}

data class WalletPurchaseVerifyResult(
    val account: WalletAccountInfo,
    val productId: String,
    val transactionId: String,
    val coinsGranted: Int,
    val alreadyProcessed: Boolean,
    val safeToConsume: Boolean
)

data class SignedBuildAuthorization(
    val payloadB64: String,
    val signatureB64Url: String,
    val signatureAlgorithm: String,
    val keyId: String
)

data class BuildReservationResult(
    val reservationId: String,
    val authorizationType: String,
    val costCoins: Int,
    val expiresAt: String,
    val coinBalance: Int,
    val reservedBalance: Int,
    val alreadyExisted: Boolean,
    val buildAuthorization: SignedBuildAuthorization? = null
)

data class BuildFinalizeResult(
    val reservationId: String,
    val status: String,
    val refunded: Boolean,
    val coinBalance: Int,
    val reservedBalance: Int
)

data class RecoveryChallengeResponse(
    val challenge: String?,
    val expiresAt: String,
    val alreadyProcessed: Boolean = false,
    val safeToConsume: Boolean = false
)

enum class BuildFinalizationOutcome {
    COMPLETE,
    CANCEL;

    companion object {
        fun fromName(raw: String?): BuildFinalizationOutcome? = when (raw?.trim()?.uppercase()) {
            "COMPLETE" -> COMPLETE
            "CANCEL" -> CANCEL
            else -> null
        }
    }
}

/**
 * Durable local build-finalization queue entry (Phase 10.2.1).
 * Contains ONLY safe metadata required to idempotently retry `/v1/build/complete` or `/v1/build/cancel`
 * across process death and device restarts. NEVER stores signing passwords, private keys, or project data.
 */
data class PendingBuildFinalization(
    val reservationId: String,
    val idempotencyKey: String,
    val outcome: BuildFinalizationOutcome,
    val projectId: Long = 0L,
    val apkOutputPath: String? = null,
    val expiresAtIso: String = "",
    val createdAtEpochMillis: Long = 0L,
    val attemptCount: Int = 0,
    val lastErrorCode: String? = null
) {
    override fun toString(): String =
        "PendingBuildFinalization(reservationId=${redactIdentifier(reservationId)}, " +
            "outcome=$outcome, attempts=$attemptCount, hasApk=${!apkOutputPath.isNullOrBlank()})"
}

/**
 * Persisted inside Android Keystore-encrypted DataStore whenever Myket succeeds
 * before the server confirms the wallet credit, allowing safe retry without re-charging
 * or consuming prematurely.
 */
data class PendingWalletPurchase(
    val sku: String,
    val itemType: String,
    val orderId: String,
    val packageName: String,
    val purchaseTimeMillis: Long,
    val originalJson: String,
    val signature: String,
    val token: String,
    val challenge: String?,
    val createdAtEpochMillis: Long,
    val recoveryChallenge: String? = null
) {
    fun toBillingPurchaseRecord(): BillingPurchaseRecord = BillingPurchaseRecord(
        sku = sku,
        itemType = itemType,
        orderId = orderId,
        packageName = packageName,
        purchaseTimeMillis = purchaseTimeMillis,
        purchaseState = 0,
        developerPayload = challenge.orEmpty(),
        originalJson = originalJson,
        signature = signature,
        token = token
    )

    override fun toString(): String =
        "PendingWalletPurchase(sku=$sku, orderId=${redactIdentifier(orderId)}, " +
            "hasRecovery=${!recoveryChallenge.isNullOrBlank()}, receipt=[REDACTED])"
}

/**
 * Non-blocking wallet sync state. The offline-first app shell always opens immediately
 * regardless of this state; cached balances are explicitly marked non-authoritative.
 */
sealed interface WalletStartupState {
    data object Checking : WalletStartupState
    data class Ready(
        val account: WalletAccountInfo,
        val oneTimeRecoveryCode: String? = null
    ) : WalletStartupState
    data class OfflineError(
        val message: String = MSG_OFFLINE_ERROR,
        val cachedAccount: WalletAccountInfo? = null
    ) : WalletStartupState
    data class ServiceError(
        val message: String,
        val cachedAccount: WalletAccountInfo? = null
    ) : WalletStartupState
}

sealed interface WalletPurchaseUiState {
    data object Idle : WalletPurchaseUiState
    data class Purchasing(val sku: String) : WalletPurchaseUiState
    data class Verifying(val sku: String) : WalletPurchaseUiState
    data class Success(val message: String) : WalletPurchaseUiState
    data class PendingRetry(val message: String) : WalletPurchaseUiState
    data object Cancelled : WalletPurchaseUiState
    data class Error(val message: String) : WalletPurchaseUiState
}
