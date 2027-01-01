package com.example.billing

import org.json.JSONObject

interface VipBackendApi {
    suspend fun requestChallenge(): ServerApiResult<ChallengeResponse>
    suspend fun verifyPurchase(
        record: BillingPurchaseRecord,
        challenge: String? = null
    ): ServerApiResult<ServerVerifyResponse>
    suspend fun restorePurchase(
        record: BillingPurchaseRecord
    ): ServerApiResult<ServerVerifyResponse>
    suspend fun getEntitlementStatus(
        compactToken: String
    ): ServerApiResult<ServerEntitlementStatusResponse>
}

/**
 * REST client for the BarnamehSaz Cloudflare Worker VIP verification backend.
 * Always verifies the server's ECDSA P-256 signature on every received entitlement before returning Success.
 */
class CloudflareVipBackendApi(
    private val config: VipBackendConfig,
    private val httpClient: HttpClientTransport,
    private val entitlementVerifier: ServerEntitlementVerifier
) : VipBackendApi {

    override suspend fun requestChallenge(): ServerApiResult<ChallengeResponse> {
        if (!config.isConfigured) {
            return ServerApiResult.Failure(ServerErrorCategory.NOT_CONFIGURED)
        }
        val res = httpClient.execute(
            url = "${config.normalizedBaseUrl}/v1/billing/challenge",
            method = "POST",
            headers = emptyMap(),
            jsonBody = "{}"
        )
        return when (res) {
            is HttpExecutionResult.NetworkError -> mapNetworkError(res)
            is HttpExecutionResult.Response -> {
                val data = res.data
                if (data.statusCode !in 200..299) {
                    return mapHttpError(data)
                }
                try {
                    val obj = JSONObject(data.body)
                    val challenge = obj.optString("challenge", "").trim()
                    val expiresAt = obj.optString("expires_at", "").trim()
                    if (!obj.optBoolean("ok", false) || challenge.isEmpty()) {
                        ServerApiResult.Failure(ServerErrorCategory.MALFORMED_RESPONSE, data.statusCode)
                    } else {
                        ServerApiResult.Success(ChallengeResponse(challenge = challenge, expiresAt = expiresAt))
                    }
                } catch (_: Throwable) {
                    ServerApiResult.Failure(ServerErrorCategory.MALFORMED_RESPONSE, data.statusCode)
                }
            }
        }
    }

    override suspend fun verifyPurchase(
        record: BillingPurchaseRecord,
        challenge: String?
    ): ServerApiResult<ServerVerifyResponse> = submitPurchase("/v1/billing/verify", record, challenge)

    override suspend fun restorePurchase(
        record: BillingPurchaseRecord
    ): ServerApiResult<ServerVerifyResponse> = submitPurchase("/v1/billing/restore", record, null)

    private suspend fun submitPurchase(
        path: String,
        record: BillingPurchaseRecord,
        challenge: String?
    ): ServerApiResult<ServerVerifyResponse> {
        if (!config.isConfigured) {
            return ServerApiResult.Failure(ServerErrorCategory.NOT_CONFIGURED)
        }
        val bodyJson = JSONObject().apply {
            put("packageName", record.packageName.ifBlank { BuildConfig_PACKAGE_FALLBACK })
            put("productId", record.sku)
            put("itemType", record.itemType.ifBlank { MYKET_ITEM_TYPE_INAPP })
            put("originalJson", record.originalJson)
            put("signature", record.signature)
            if (!challenge.isNullOrBlank()) {
                put("challenge", challenge)
            }
        }.toString()

        val res = httpClient.execute(
            url = "${config.normalizedBaseUrl}$path",
            method = "POST",
            headers = emptyMap(),
            jsonBody = bodyJson
        )
        return when (res) {
            is HttpExecutionResult.NetworkError -> mapNetworkError(res)
            is HttpExecutionResult.Response -> {
                val data = res.data
                if (data.statusCode !in 200..299) {
                    return mapHttpError(data)
                }
                parseAndVerifyEntitlementResponse(data)
            }
        }
    }

    override suspend fun getEntitlementStatus(
        compactToken: String
    ): ServerApiResult<ServerEntitlementStatusResponse> {
        if (!config.isConfigured) {
            return ServerApiResult.Failure(ServerErrorCategory.NOT_CONFIGURED)
        }
        if (compactToken.isBlank()) {
            return ServerApiResult.Failure(ServerErrorCategory.INVALID_SIGNATURE)
        }
        val res = httpClient.execute(
            url = "${config.normalizedBaseUrl}/v1/entitlement",
            method = "GET",
            headers = mapOf("Authorization" to "Bearer ${compactToken.trim()}"),
            jsonBody = null
        )
        return when (res) {
            is HttpExecutionResult.NetworkError -> mapNetworkError(res)
            is HttpExecutionResult.Response -> {
                val data = res.data
                if (data.statusCode !in 200..299) {
                    return mapHttpError(data)
                }
                try {
                    val obj = JSONObject(data.body)
                    if (!obj.optBoolean("ok", false)) {
                        return ServerApiResult.Failure(ServerErrorCategory.MALFORMED_RESPONSE, data.statusCode)
                    }
                    val active = obj.optBoolean("active", false)
                    val permanent = obj.optBoolean("permanent", false)
                    if (!active) {
                        return ServerApiResult.Success(
                            ServerEntitlementStatusResponse(active = false, permanent = false)
                        )
                    }
                    val envObj = obj.optJSONObject("entitlement")
                    val envelope = envObj?.let(SignedEntitlementEnvelope::fromJsonObject)
                        ?: return ServerApiResult.Failure(ServerErrorCategory.MALFORMED_RESPONSE, data.statusCode)
                    when (val check = entitlementVerifier.verify(envelope)) {
                        is EntitlementSignatureCheckResult.Valid ->
                            ServerApiResult.Success(
                                ServerEntitlementStatusResponse(
                                    active = true,
                                    permanent = permanent && check.payload.permanent,
                                    envelope = envelope,
                                    verifiedPayload = check.payload
                                )
                            )
                        is EntitlementSignatureCheckResult.Invalid ->
                            ServerApiResult.Failure(
                                category = ServerErrorCategory.INVALID_SIGNATURE,
                                httpStatus = data.statusCode,
                                message = check.reason
                            )
                    }
                } catch (_: Throwable) {
                    ServerApiResult.Failure(ServerErrorCategory.MALFORMED_RESPONSE, data.statusCode)
                }
            }
        }
    }

    private fun parseAndVerifyEntitlementResponse(data: HttpResponseData): ServerApiResult<ServerVerifyResponse> {
        return try {
            val obj = JSONObject(data.body)
            if (!obj.optBoolean("ok", false)) {
                return ServerApiResult.Failure(ServerErrorCategory.MALFORMED_RESPONSE, data.statusCode)
            }
            val vipStatus = obj.optString("vip_status", "")
            val permanent = obj.optBoolean("permanent", false)
            if (vipStatus != "ACTIVE" || !permanent) {
                return ServerApiResult.Failure(ServerErrorCategory.REJECTED_BY_SERVER, data.statusCode)
            }
            val envObj = obj.optJSONObject("entitlement")
            val envelope = envObj?.let(SignedEntitlementEnvelope::fromJsonObject)
                ?: return ServerApiResult.Failure(ServerErrorCategory.MALFORMED_RESPONSE, data.statusCode)

            when (val check = entitlementVerifier.verify(envelope)) {
                is EntitlementSignatureCheckResult.Valid ->
                    ServerApiResult.Success(
                        ServerVerifyResponse(
                            active = true,
                            permanent = true,
                            restored = obj.optBoolean("restored", false),
                            verificationMethod = obj.optString("verification_method", ""),
                            envelope = envelope,
                            verifiedPayload = check.payload
                        )
                    )
                is EntitlementSignatureCheckResult.Invalid ->
                    ServerApiResult.Failure(
                        category = ServerErrorCategory.INVALID_SIGNATURE,
                        httpStatus = data.statusCode,
                        message = check.reason
                    )
            }
        } catch (_: Throwable) {
            ServerApiResult.Failure(ServerErrorCategory.MALFORMED_RESPONSE, data.statusCode)
        }
    }

    private fun mapNetworkError(err: HttpExecutionResult.NetworkError): ServerApiResult.Failure =
        ServerApiResult.Failure(
            category = if (err.isTimeout) ServerErrorCategory.TIMEOUT else ServerErrorCategory.SERVER_UNAVAILABLE,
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
            code == "INVALID_CHALLENGE" -> ServerErrorCategory.CHALLENGE_INVALID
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

    companion object {
        private const val BuildConfig_PACKAGE_FALLBACK = "com.barnamehsaz.app"
    }
}
