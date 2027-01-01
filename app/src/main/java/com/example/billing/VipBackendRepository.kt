package com.example.billing

/**
 * Coordinates server-side verification requests against the Cloudflare Worker backend
 * and exposes clean Persian user-facing error descriptions.
 */
class VipBackendRepository(
    val config: VipBackendConfig,
    private val api: VipBackendApi,
    val entitlementVerifier: ServerEntitlementVerifier,
    private val connectivityChecker: () -> Boolean = { true }
) {
    val isConfigured: Boolean get() = config.isConfigured

    fun isOnline(): Boolean = try {
        connectivityChecker()
    } catch (_: Throwable) {
        false
    }

    suspend fun fetchChallengeIfAvailable(): String? {
        if (!config.isConfigured || !isOnline()) return null
        return when (val res = api.requestChallenge()) {
            is ServerApiResult.Success -> res.data.challenge
            is ServerApiResult.Failure -> null
        }
    }

    suspend fun verifyPurchaseOnServer(
        record: BillingPurchaseRecord,
        challenge: String?
    ): ServerApiResult<ServerVerifyResponse> {
        if (!config.isConfigured) {
            return ServerApiResult.Failure(ServerErrorCategory.NOT_CONFIGURED)
        }
        if (!isOnline()) {
            return ServerApiResult.Failure(ServerErrorCategory.NO_INTERNET)
        }
        return api.verifyPurchase(record, challenge)
    }

    suspend fun restorePurchaseOnServer(
        record: BillingPurchaseRecord
    ): ServerApiResult<ServerVerifyResponse> {
        if (!config.isConfigured) {
            return ServerApiResult.Failure(ServerErrorCategory.NOT_CONFIGURED)
        }
        if (!isOnline()) {
            return ServerApiResult.Failure(ServerErrorCategory.NO_INTERNET)
        }
        return api.restorePurchase(record)
    }

    suspend fun checkEntitlementOnline(
        envelope: SignedEntitlementEnvelope
    ): ServerApiResult<ServerEntitlementStatusResponse> {
        if (!config.isConfigured) {
            return ServerApiResult.Failure(ServerErrorCategory.NOT_CONFIGURED)
        }
        if (!isOnline()) {
            return ServerApiResult.Failure(ServerErrorCategory.NO_INTERNET)
        }
        return api.getEntitlementStatus(envelope.toCompactToken())
    }

    companion object {
        fun toUserFacingMessage(category: ServerErrorCategory): String = when (category) {
            ServerErrorCategory.NOT_CONFIGURED ->
                "سرور تأیید خرید هنوز پیکربندی نشده است."
            ServerErrorCategory.NO_INTERNET ->
                "برای تأیید یا بازیابی خرید، اتصال اینترنت لازم است."
            ServerErrorCategory.TIMEOUT ->
                "زمان اتصال به سرور به پایان رسید. لطفاً دوباره تلاش کنید."
            ServerErrorCategory.SERVER_UNAVAILABLE ->
                "سرور تأیید موقتاً در دسترس نیست. لطفاً چند لحظه بعد دوباره تلاش کنید."
            ServerErrorCategory.RATE_LIMITED ->
                "تعداد درخواست‌ها زیاد است. لطفاً کمی صبر کرده و دوباره تلاش کنید."
            ServerErrorCategory.INVALID_SIGNATURE ->
                "امضای دیجیتال پاسخ یا خرید نامعتبر است."
            ServerErrorCategory.ENTITLEMENT_REVOKED ->
                "این خرید دیگر معتبر نیست."
            ServerErrorCategory.CHALLENGE_INVALID ->
                "شناسه امنیتی درخواست منقضی یا تکراری است. لطفاً بازیابی خرید را بزنید."
            ServerErrorCategory.REJECTED_BY_SERVER ->
                "خرید توسط سرور تأیید نشد."
            ServerErrorCategory.MALFORMED_RESPONSE ->
                "پاسخ سرور نامعتبر بود. لطفاً دوباره تلاش کنید."
            ServerErrorCategory.UNKNOWN ->
                "خطای غیرمنتظره در تأیید خرید رخ داد."
        }
    }
}
