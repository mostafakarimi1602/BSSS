package com.example.billing

import org.json.JSONObject

interface WalletBackendApi {
    val isConfigured: Boolean
    suspend fun createAnonymousAccount(): ServerApiResult<AnonymousAccountCreationResult>
    suspend fun recoverAccount(recoveryCode: String, optionalUserId: String? = null): ServerApiResult<AccountRecoveryResult>
    suspend fun getAccountMe(authToken: String): ServerApiResult<WalletAccountInfo>
    suspend fun getWallet(authToken: String): ServerApiResult<WalletAccountInfo>
    suspend fun getWalletTransactions(
        authToken: String,
        limit: Int = 25,
        offset: Int = 0
    ): ServerApiResult<WalletTransactionsPage>
    suspend fun requestChallenge(
        authToken: String?,
        productId: String? = null
    ): ServerApiResult<ChallengeResponse>
    suspend fun requestRecoveryChallenge(
        authToken: String,
        record: BillingPurchaseRecord
    ): ServerApiResult<RecoveryChallengeResponse>
    suspend fun verifyPurchase(
        authToken: String,
        record: BillingPurchaseRecord,
        challenge: String? = null
    ): ServerApiResult<WalletPurchaseVerifyResult>
    suspend fun restorePurchase(
        authToken: String,
        record: BillingPurchaseRecord? = null,
        challenge: String? = null
    ): ServerApiResult<WalletAccountInfo>
    suspend fun reserveBuild(
        authToken: String,
        idempotencyKey: String
    ): ServerApiResult<BuildReservationResult>
    suspend fun completeBuild(
        authToken: String,
        reservationId: String,
        idempotencyKey: String
    ): ServerApiResult<BuildFinalizeResult>
    suspend fun cancelBuild(
        authToken: String,
        reservationId: String,
        idempotencyKey: String
    ): ServerApiResult<BuildFinalizeResult>
}

/**
 * REST client for BarnamehSaz Phase 10.1 Cloudflare Worker wallet & subscription endpoints.
 * Uses existing HTTPS-only [HttpClientTransport] (`SecureHttpClient`).
 * Never logs bearer tokens, recovery codes, or raw Myket purchase tokens.
 */
class CloudflareWalletBackendApi(
    private val config: VipBackendConfig,
    private val httpClient: HttpClientTransport
) : WalletBackendApi {

    override val isConfigured: Boolean
        get() = config.isValidBaseUrl

    override suspend fun createAnonymousAccount(): ServerApiResult<AnonymousAccountCreationResult> {
        if (!isConfigured) return ServerApiResult.Failure(ServerErrorCategory.NOT_CONFIGURED)
        val res = httpClient.execute(
            url = "${config.normalizedBaseUrl}/v1/account/anonymous",
            method = "POST",
            headers = emptyMap(),
            jsonBody = "{}"
        )
        return when (res) {
            is HttpExecutionResult.NetworkError -> mapNetworkError(res)
            is HttpExecutionResult.Response -> {
                if (res.data.statusCode !in 200..299) return mapHttpError(res.data)
                parseOrMalformed(res.data) { obj ->
                    val token = obj.optString("auth_token", "").trim()
                    val code = obj.optString("recovery_code", "").trim()
                    if (!obj.optBoolean("ok", false) || token.isEmpty() || code.isEmpty()) return@parseOrMalformed null
                    AnonymousAccountCreationResult(
                        account = parseAccount(obj),
                        authToken = token,
                        sessionExpiresAt = obj.optString("session_expires_at", ""),
                        recoveryCode = code
                    )
                }
            }
        }
    }

    override suspend fun recoverAccount(
        recoveryCode: String,
        optionalUserId: String?
    ): ServerApiResult<AccountRecoveryResult> {
        if (!isConfigured) return ServerApiResult.Failure(ServerErrorCategory.NOT_CONFIGURED)
        val body = JSONObject().apply {
            put("recovery_code", recoveryCode.trim())
            if (!optionalUserId.isNullOrBlank()) put("user_id", optionalUserId.trim())
        }.toString()
        val res = httpClient.execute(
            url = "${config.normalizedBaseUrl}/v1/account/recover",
            method = "POST",
            headers = emptyMap(),
            jsonBody = body
        )
        return when (res) {
            is HttpExecutionResult.NetworkError -> mapNetworkError(res)
            is HttpExecutionResult.Response -> {
                if (res.data.statusCode !in 200..299) return mapHttpError(res.data)
                parseOrMalformed(res.data) { obj ->
                    val token = obj.optString("auth_token", "").trim()
                    if (!obj.optBoolean("ok", false) || token.isEmpty()) return@parseOrMalformed null
                    AccountRecoveryResult(
                        account = parseAccount(obj),
                        authToken = token,
                        sessionExpiresAt = obj.optString("session_expires_at", "")
                    )
                }
            }
        }
    }

    override suspend fun getAccountMe(authToken: String): ServerApiResult<WalletAccountInfo> =
        getAccountEndpoint("/v1/account/me", authToken)

    override suspend fun getWallet(authToken: String): ServerApiResult<WalletAccountInfo> =
        getAccountEndpoint("/v1/wallet", authToken)

    private suspend fun getAccountEndpoint(
        path: String,
        authToken: String
    ): ServerApiResult<WalletAccountInfo> {
        if (!isConfigured) return ServerApiResult.Failure(ServerErrorCategory.NOT_CONFIGURED)
        val res = httpClient.execute(
            url = "${config.normalizedBaseUrl}$path",
            method = "GET",
            headers = authHeaders(authToken),
            jsonBody = null
        )
        return when (res) {
            is HttpExecutionResult.NetworkError -> mapNetworkError(res)
            is HttpExecutionResult.Response -> {
                if (res.data.statusCode !in 200..299) return mapHttpError(res.data)
                parseOrMalformed(res.data) { obj ->
                    if (!obj.optBoolean("ok", false)) return@parseOrMalformed null
                    parseAccount(obj)
                }
            }
        }
    }

    override suspend fun getWalletTransactions(
        authToken: String,
        limit: Int,
        offset: Int
    ): ServerApiResult<WalletTransactionsPage> {
        if (!isConfigured) return ServerApiResult.Failure(ServerErrorCategory.NOT_CONFIGURED)
        val safeLimit = limit.coerceIn(1, 100)
        val safeOffset = offset.coerceAtLeast(0)
        val res = httpClient.execute(
            url = "${config.normalizedBaseUrl}/v1/wallet/transactions?limit=$safeLimit&offset=$safeOffset",
            method = "GET",
            headers = authHeaders(authToken),
            jsonBody = null
        )
        return when (res) {
            is HttpExecutionResult.NetworkError -> mapNetworkError(res)
            is HttpExecutionResult.Response -> {
                if (res.data.statusCode !in 200..299) return mapHttpError(res.data)
                parseOrMalformed(res.data) { obj ->
                    if (!obj.optBoolean("ok", false)) return@parseOrMalformed null
                    val arr = obj.optJSONArray("transactions")
                    val list = buildList {
                        if (arr != null) {
                            for (i in 0 until arr.length()) {
                                val e = arr.optJSONObject(i) ?: continue
                                val meta = e.optJSONObject("metadata")
                                add(
                                    CoinLedgerEntry(
                                        id = e.optLong("id", 0L),
                                        transactionType = e.optString("transaction_type", ""),
                                        amount = e.optInt("amount", 0),
                                        balanceAfter = e.optInt("balance_after", 0),
                                        referenceId = e.optString("reference_id", ""),
                                        createdAt = e.optString("created_at", ""),
                                        productId = meta?.optString("product_id", "")?.ifBlank { null }
                                    )
                                )
                            }
                        }
                    }
                    WalletTransactionsPage(
                        total = obj.optInt("total", list.size),
                        limit = obj.optInt("limit", safeLimit),
                        offset = obj.optInt("offset", safeOffset),
                        entries = list
                    )
                }
            }
        }
    }

    override suspend fun requestChallenge(
        authToken: String?,
        productId: String?
    ): ServerApiResult<ChallengeResponse> {
        if (!isConfigured) return ServerApiResult.Failure(ServerErrorCategory.NOT_CONFIGURED)
        val body = JSONObject().apply {
            if (!productId.isNullOrBlank()) put("product_id", productId)
        }.toString()
        val headers = if (!authToken.isNullOrBlank()) authHeaders(authToken) else emptyMap()
        val res = httpClient.execute(
            url = "${config.normalizedBaseUrl}/v1/billing/challenge",
            method = "POST",
            headers = headers,
            jsonBody = body
        )
        return when (res) {
            is HttpExecutionResult.NetworkError -> mapNetworkError(res)
            is HttpExecutionResult.Response -> {
                if (res.data.statusCode !in 200..299) return mapHttpError(res.data)
                parseOrMalformed(res.data) { obj ->
                    val ch = obj.optString("challenge", "").trim()
                    if (!obj.optBoolean("ok", false) || ch.isEmpty()) return@parseOrMalformed null
                    ChallengeResponse(challenge = ch, expiresAt = obj.optString("expires_at", ""))
                }
            }
        }
    }

    override suspend fun requestRecoveryChallenge(
        authToken: String,
        record: BillingPurchaseRecord
    ): ServerApiResult<RecoveryChallengeResponse> {
        if (!isConfigured) return ServerApiResult.Failure(ServerErrorCategory.NOT_CONFIGURED)
        val body = JSONObject().apply {
            put("original_json", record.originalJson)
            put("signature", record.signature)
            put("item_type", record.itemType.ifBlank { MYKET_ITEM_TYPE_INAPP })
            if (record.packageName.isNotBlank()) put("package_name", record.packageName)
            if (record.sku.isNotBlank()) put("product_id", record.sku)
        }.toString()
        val res = httpClient.execute(
            url = "${config.normalizedBaseUrl}/v1/billing/challenge/recovery",
            method = "POST",
            headers = authHeaders(authToken),
            jsonBody = body
        )
        return when (res) {
            is HttpExecutionResult.NetworkError -> mapNetworkError(res)
            is HttpExecutionResult.Response -> {
                if (res.data.statusCode !in 200..299) return mapHttpError(res.data)
                parseOrMalformed(res.data) { obj ->
                    if (!obj.optBoolean("ok", false)) return@parseOrMalformed null
                    val alreadyProcessed = obj.optBoolean("already_processed", false)
                    val ch = obj.optString("challenge", "").trim().ifBlank { null }
                    if (!alreadyProcessed && ch.isNullOrBlank()) return@parseOrMalformed null
                    RecoveryChallengeResponse(
                        challenge = ch,
                        expiresAt = obj.optString("expires_at", ""),
                        alreadyProcessed = alreadyProcessed,
                        safeToConsume = obj.optBoolean("safe_to_consume", false)
                    )
                }
            }
        }
    }

    override suspend fun verifyPurchase(
        authToken: String,
        record: BillingPurchaseRecord,
        challenge: String?
    ): ServerApiResult<WalletPurchaseVerifyResult> {
        if (!isConfigured) return ServerApiResult.Failure(ServerErrorCategory.NOT_CONFIGURED)
        val body = JSONObject().apply {
            put("original_json", record.originalJson)
            put("signature", record.signature)
            put("item_type", record.itemType.ifBlank { MYKET_ITEM_TYPE_INAPP })
            if (record.packageName.isNotBlank()) put("package_name", record.packageName)
            if (record.sku.isNotBlank()) put("product_id", record.sku)
            if (!challenge.isNullOrBlank()) put("challenge", challenge)
        }.toString()
        val res = httpClient.execute(
            url = "${config.normalizedBaseUrl}/v1/billing/verify",
            method = "POST",
            headers = authHeaders(authToken),
            jsonBody = body
        )
        return when (res) {
            is HttpExecutionResult.NetworkError -> mapNetworkError(res)
            is HttpExecutionResult.Response -> {
                if (res.data.statusCode !in 200..299) return mapHttpError(res.data)
                parseOrMalformed(res.data) { obj ->
                    if (!obj.optBoolean("ok", false)) return@parseOrMalformed null
                    WalletPurchaseVerifyResult(
                        account = parseAccount(obj),
                        productId = obj.optString("product_id", record.sku),
                        transactionId = obj.optString("transaction_id", ""),
                        coinsGranted = obj.optInt("coins_granted", 0),
                        alreadyProcessed = obj.optBoolean("already_processed", false),
                        safeToConsume = obj.optBoolean("safe_to_consume", false)
                    )
                }
            }
        }
    }

    override suspend fun restorePurchase(
        authToken: String,
        record: BillingPurchaseRecord?,
        challenge: String?
    ): ServerApiResult<WalletAccountInfo> {
        if (!isConfigured) return ServerApiResult.Failure(ServerErrorCategory.NOT_CONFIGURED)
        val body = if (record != null) {
            JSONObject().apply {
                put("original_json", record.originalJson)
                put("signature", record.signature)
                put("item_type", record.itemType.ifBlank { MYKET_ITEM_TYPE_INAPP })
                if (record.packageName.isNotBlank()) put("package_name", record.packageName)
                if (record.sku.isNotBlank()) put("product_id", record.sku)
                if (!challenge.isNullOrBlank()) put("challenge", challenge)
            }.toString()
        } else {
            "{}"
        }
        val res = httpClient.execute(
            url = "${config.normalizedBaseUrl}/v1/billing/restore",
            method = "POST",
            headers = authHeaders(authToken),
            jsonBody = body
        )
        return when (res) {
            is HttpExecutionResult.NetworkError -> mapNetworkError(res)
            is HttpExecutionResult.Response -> {
                if (res.data.statusCode !in 200..299) return mapHttpError(res.data)
                parseOrMalformed(res.data) { obj ->
                    if (!obj.optBoolean("ok", false)) return@parseOrMalformed null
                    parseAccount(obj)
                }
            }
        }
    }

    override suspend fun reserveBuild(
        authToken: String,
        idempotencyKey: String
    ): ServerApiResult<BuildReservationResult> {
        if (!isConfigured) return ServerApiResult.Failure(ServerErrorCategory.NOT_CONFIGURED)
        val body = JSONObject().apply { put("idempotency_key", idempotencyKey) }.toString()
        val res = httpClient.execute(
            url = "${config.normalizedBaseUrl}/v1/build/reserve",
            method = "POST",
            headers = authHeaders(authToken),
            jsonBody = body
        )
        return when (res) {
            is HttpExecutionResult.NetworkError -> mapNetworkError(res)
            is HttpExecutionResult.Response -> {
                if (res.data.statusCode !in 200..299) return mapHttpError(res.data)
                parseOrMalformed(res.data) { obj ->
                    val rid = obj.optString("reservation_id", "").trim()
                    if (!obj.optBoolean("ok", false) || rid.isEmpty()) return@parseOrMalformed null
                    val authObj = obj.optJSONObject("build_authorization")
                    val signedAuth = if (authObj != null) {
                        val payloadB64 = authObj.optString("payload_b64", "").trim()
                        val signature = authObj.optString("signature", "").trim()
                        val algorithm = authObj.optString("signature_algorithm", "").trim()
                        val keyId = authObj.optString("key_id", "").trim()
                        if (payloadB64.isNotEmpty() && signature.isNotEmpty() && algorithm.isNotEmpty() && keyId.isNotEmpty()) {
                            SignedBuildAuthorization(
                                payloadB64 = payloadB64,
                                signatureB64Url = signature,
                                signatureAlgorithm = algorithm,
                                keyId = keyId
                            )
                        } else {
                            null
                        }
                    } else {
                        null
                    }
                    BuildReservationResult(
                        reservationId = rid,
                        authorizationType = obj.optString("authorization_type", "COIN"),
                        costCoins = obj.optInt("cost_coins", 1),
                        expiresAt = obj.optString("expires_at", ""),
                        coinBalance = obj.optInt("coin_balance", 0),
                        reservedBalance = obj.optInt("reserved_balance", 0),
                        alreadyExisted = obj.optBoolean("already_existed", false),
                        buildAuthorization = signedAuth
                    )
                }
            }
        }
    }

    override suspend fun completeBuild(
        authToken: String,
        reservationId: String,
        idempotencyKey: String
    ): ServerApiResult<BuildFinalizeResult> =
        finalizeBuild("/v1/build/complete", authToken, reservationId, idempotencyKey)

    override suspend fun cancelBuild(
        authToken: String,
        reservationId: String,
        idempotencyKey: String
    ): ServerApiResult<BuildFinalizeResult> =
        finalizeBuild("/v1/build/cancel", authToken, reservationId, idempotencyKey)

    private suspend fun finalizeBuild(
        path: String,
        authToken: String,
        reservationId: String,
        idempotencyKey: String
    ): ServerApiResult<BuildFinalizeResult> {
        if (!isConfigured) return ServerApiResult.Failure(ServerErrorCategory.NOT_CONFIGURED)
        val body = JSONObject().apply {
            put("reservation_id", reservationId)
            put("idempotency_key", idempotencyKey)
        }.toString()
        val res = httpClient.execute(
            url = "${config.normalizedBaseUrl}$path",
            method = "POST",
            headers = authHeaders(authToken),
            jsonBody = body
        )
        return when (res) {
            is HttpExecutionResult.NetworkError -> mapNetworkError(res)
            is HttpExecutionResult.Response -> {
                if (res.data.statusCode !in 200..299) return mapHttpError(res.data)
                parseOrMalformed(res.data) { obj ->
                    if (!obj.optBoolean("ok", false)) return@parseOrMalformed null
                    BuildFinalizeResult(
                        reservationId = obj.optString("reservation_id", reservationId),
                        status = obj.optString("status", ""),
                        refunded = obj.optBoolean("refunded", false),
                        coinBalance = obj.optInt("coin_balance", 0),
                        reservedBalance = obj.optInt("reserved_balance", 0)
                    )
                }
            }
        }
    }

    private fun authHeaders(token: String): Map<String, String> =
        mapOf("Authorization" to "Bearer ${token.trim()}")

    private fun parseAccount(obj: JSONObject): WalletAccountInfo = WalletAccountInfo(
        userId = obj.optString("user_id", ""),
        coinBalance = obj.optInt("coin_balance", 0),
        reservedBalance = obj.optInt("reserved_balance", 0),
        subscriptionStatus = SubscriptionStatus.fromServer(obj.optString("subscription_status", "")),
        subscriptionStart = obj.optString("subscription_start", "").ifBlank { null },
        subscriptionEnd = obj.optString("subscription_end", "").ifBlank { null },
        unlimitedBuilds = obj.optBoolean("unlimited_builds", false),
        accountCreationDate = obj.optString("account_creation_date", "").ifBlank { null },
        updatedAt = obj.optString("updated_at", "").ifBlank { null }
    )

    private inline fun <T> parseOrMalformed(
        data: HttpResponseData,
        parser: (JSONObject) -> T?
    ): ServerApiResult<T> = try {
        val obj = JSONObject(data.body)
        val parsed = parser(obj)
        if (parsed != null) {
            ServerApiResult.Success(parsed)
        } else {
            ServerApiResult.Failure(ServerErrorCategory.MALFORMED_RESPONSE, data.statusCode)
        }
    } catch (_: Throwable) {
        ServerApiResult.Failure(ServerErrorCategory.MALFORMED_RESPONSE, data.statusCode)
    }

    private fun mapNetworkError(err: HttpExecutionResult.NetworkError): ServerApiResult.Failure =
        ServerApiResult.Failure(
            category = if (err.isTimeout) ServerErrorCategory.TIMEOUT else ServerErrorCategory.NO_INTERNET,
            message = err.reason
        )

    private fun mapHttpError(data: HttpResponseData): ServerApiResult.Failure {
        val code = try {
            JSONObject(data.body).optJSONObject("error")?.optString("code", "").orEmpty()
        } catch (_: Throwable) {
            ""
        }.ifBlank { null }

        val category = when {
            data.statusCode == 429 || code == "RATE_LIMITED" -> ServerErrorCategory.RATE_LIMITED
            code == "INVALID_MYKET_SIGNATURE" || code == "INVALID_ENTITLEMENT_SIGNATURE" ->
                ServerErrorCategory.INVALID_SIGNATURE
            code == "ENTITLEMENT_REVOKED" -> ServerErrorCategory.ENTITLEMENT_REVOKED
            code == "INVALID_CHALLENGE" || code == "CHALLENGE_REQUIRED" || code == "CHALLENGE_EXPIRED" ->
                ServerErrorCategory.CHALLENGE_INVALID
            data.statusCode == 503 && code == "SERVER_MISCONFIGURED" -> ServerErrorCategory.NOT_CONFIGURED
            data.statusCode >= 500 || code == "MYKET_API_UNAVAILABLE" -> ServerErrorCategory.SERVER_UNAVAILABLE
            data.statusCode in 400..499 -> ServerErrorCategory.REJECTED_BY_SERVER
            else -> ServerErrorCategory.UNKNOWN
        }
        return ServerApiResult.Failure(
            category = category,
            httpStatus = data.statusCode,
            errorCode = code
        )
    }
}
