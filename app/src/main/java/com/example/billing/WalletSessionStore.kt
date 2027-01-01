package com.example.billing

import android.content.Context
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

private val Context.walletSessionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "barnamehsaz_wallet_session_secure"
)

data class StoredWalletSession(
    val userId: String,
    val authToken: String,
    val sessionExpiresAt: String,
    val recoveryConfirmed: Boolean,
    val accountCreationDate: String? = null
) {
    override fun toString(): String =
        "StoredWalletSession(userId=${if (userId.length > 8) userId.take(6) + "..." else userId}, " +
            "authToken=[REDACTED], recoveryConfirmed=$recoveryConfirmed)"
}

interface WalletSessionStore {
    suspend fun readSession(): StoredWalletSession?
    suspend fun saveSession(session: StoredWalletSession)
    suspend fun markRecoveryConfirmed()
    suspend fun clearSession()
    suspend fun readPendingPurchases(): List<PendingWalletPurchase>
    suspend fun savePendingPurchases(items: List<PendingWalletPurchase>)
    suspend fun readPendingBuildFinalizations(): List<PendingBuildFinalization>
    suspend fun savePendingBuildFinalizations(items: List<PendingBuildFinalization>)
    suspend fun readLastKnownAccount(): WalletAccountInfo?
    suspend fun saveLastKnownAccount(account: WalletAccountInfo)
}

/**
 * Persists session tokens, pending unverified Myket purchases, and last-known account snapshot
 * using Android Keystore AES-256-GCM authenticated encryption inside DataStore.
 *
 * Security rules:
 * - The plaintext recovery code is NEVER persisted to disk.
 * - Device hardware IDs / IMEI / MAC / advertising ID are never read or stored.
 * - Corrupt/tampered entries fail closed (treated as null / empty).
 */
class DataStoreWalletSessionStore(
    private val context: Context,
    private val cipher: EntitlementCipher = AndroidKeystoreEntitlementCipher(WALLET_KEY_ALIAS)
) : WalletSessionStore {

    override suspend fun readSession(): StoredWalletSession? {
        val prefs = context.walletSessionDataStore.data.first()
        val raw = decryptString(prefs[KEY_SESSION_CT], prefs[KEY_SESSION_IV], prefs[KEY_SESSION_ALIAS])
            ?: return null
        return try {
            val obj = JSONObject(raw)
            val userId = obj.optString("user_id", "").trim()
            val token = obj.optString("auth_token", "").trim()
            val expiresAt = obj.optString("session_expires_at", "").trim()
            if (userId.isEmpty() || token.isEmpty()) return null
            StoredWalletSession(
                userId = userId,
                authToken = token,
                sessionExpiresAt = expiresAt,
                recoveryConfirmed = obj.optBoolean("recovery_confirmed", false),
                accountCreationDate = obj.optString("account_creation_date", "").ifBlank { null }
            )
        } catch (_: Throwable) {
            null
        }
    }

    override suspend fun saveSession(session: StoredWalletSession) {
        val json = JSONObject().apply {
            put("user_id", session.userId)
            put("auth_token", session.authToken)
            put("session_expires_at", session.sessionExpiresAt)
            put("recovery_confirmed", session.recoveryConfirmed)
            if (!session.accountCreationDate.isNullOrBlank()) {
                put("account_creation_date", session.accountCreationDate)
            }
        }.toString()
        val enc = cipher.encrypt(json.toByteArray(Charsets.UTF_8))
        context.walletSessionDataStore.edit { prefs ->
            prefs[KEY_SESSION_CT] = enc.ciphertextBase64
            prefs[KEY_SESSION_IV] = enc.ivBase64
            prefs[KEY_SESSION_ALIAS] = enc.keyAlias
        }
    }

    override suspend fun markRecoveryConfirmed() {
        val existing = readSession() ?: return
        saveSession(existing.copy(recoveryConfirmed = true))
    }

    override suspend fun clearSession() {
        context.walletSessionDataStore.edit { prefs ->
            prefs.remove(KEY_SESSION_CT)
            prefs.remove(KEY_SESSION_IV)
            prefs.remove(KEY_SESSION_ALIAS)
            prefs.remove(KEY_ACCOUNT_CT)
            prefs.remove(KEY_ACCOUNT_IV)
            prefs.remove(KEY_ACCOUNT_ALIAS)
        }
    }

    override suspend fun readPendingPurchases(): List<PendingWalletPurchase> {
        val prefs = context.walletSessionDataStore.data.first()
        val raw = decryptString(prefs[KEY_PENDING_CT], prefs[KEY_PENDING_IV], prefs[KEY_PENDING_ALIAS])
            ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val sku = obj.optString("sku", "").trim()
                    val orig = obj.optString("original_json", "")
                    val sig = obj.optString("signature", "")
                    if (sku.isEmpty() || orig.isEmpty() || sig.isEmpty()) continue
                    add(
                        PendingWalletPurchase(
                            sku = sku,
                            itemType = obj.optString("item_type", MYKET_ITEM_TYPE_INAPP),
                            orderId = obj.optString("order_id", ""),
                            packageName = obj.optString("package_name", ""),
                            purchaseTimeMillis = obj.optLong("purchase_time_ms", 0L),
                            originalJson = orig,
                            signature = sig,
                            token = obj.optString("token", ""),
                            challenge = obj.optString("challenge", "").ifBlank { null },
                            createdAtEpochMillis = obj.optLong("created_at_ms", 0L),
                            recoveryChallenge = obj.optString("recovery_challenge", "").ifBlank { null }
                        )
                    )
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    override suspend fun savePendingPurchases(items: List<PendingWalletPurchase>) {
        if (items.isEmpty()) {
            context.walletSessionDataStore.edit { prefs ->
                prefs.remove(KEY_PENDING_CT)
                prefs.remove(KEY_PENDING_IV)
                prefs.remove(KEY_PENDING_ALIAS)
            }
            return
        }
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("sku", item.sku)
                    put("item_type", item.itemType)
                    put("order_id", item.orderId)
                    put("package_name", item.packageName)
                    put("purchase_time_ms", item.purchaseTimeMillis)
                    put("original_json", item.originalJson)
                    put("signature", item.signature)
                    put("token", item.token)
                    if (!item.challenge.isNullOrBlank()) put("challenge", item.challenge)
                    if (!item.recoveryChallenge.isNullOrBlank()) put("recovery_challenge", item.recoveryChallenge)
                    put("created_at_ms", item.createdAtEpochMillis)
                }
            )
        }
        val enc = cipher.encrypt(arr.toString().toByteArray(Charsets.UTF_8))
        context.walletSessionDataStore.edit { prefs ->
            prefs[KEY_PENDING_CT] = enc.ciphertextBase64
            prefs[KEY_PENDING_IV] = enc.ivBase64
            prefs[KEY_PENDING_ALIAS] = enc.keyAlias
        }
    }

    override suspend fun readPendingBuildFinalizations(): List<PendingBuildFinalization> {
        val prefs = context.walletSessionDataStore.data.first()
        val raw = decryptString(prefs[KEY_FINALIZATION_CT], prefs[KEY_FINALIZATION_IV], prefs[KEY_FINALIZATION_ALIAS])
            ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val resId = obj.optString("reservation_id", "").trim()
                    val key = obj.optString("idempotency_key", "").trim()
                    val outcome = BuildFinalizationOutcome.fromName(obj.optString("outcome", ""))
                    if (resId.isEmpty() || key.isEmpty() || outcome == null) continue
                    add(
                        PendingBuildFinalization(
                            reservationId = resId,
                            idempotencyKey = key,
                            outcome = outcome,
                            projectId = obj.optLong("project_id", 0L),
                            apkOutputPath = obj.optString("apk_output_path", "").ifBlank { null },
                            expiresAtIso = obj.optString("expires_at", ""),
                            createdAtEpochMillis = obj.optLong("created_at_ms", 0L),
                            attemptCount = obj.optInt("attempt_count", 0),
                            lastErrorCode = obj.optString("last_error_code", "").ifBlank { null }
                        )
                    )
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    override suspend fun savePendingBuildFinalizations(items: List<PendingBuildFinalization>) {
        if (items.isEmpty()) {
            context.walletSessionDataStore.edit { prefs ->
                prefs.remove(KEY_FINALIZATION_CT)
                prefs.remove(KEY_FINALIZATION_IV)
                prefs.remove(KEY_FINALIZATION_ALIAS)
            }
            return
        }
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("reservation_id", item.reservationId)
                    put("idempotency_key", item.idempotencyKey)
                    put("outcome", item.outcome.name)
                    put("project_id", item.projectId)
                    if (!item.apkOutputPath.isNullOrBlank()) put("apk_output_path", item.apkOutputPath)
                    if (item.expiresAtIso.isNotBlank()) put("expires_at", item.expiresAtIso)
                    put("created_at_ms", item.createdAtEpochMillis)
                    put("attempt_count", item.attemptCount)
                    if (!item.lastErrorCode.isNullOrBlank()) put("last_error_code", item.lastErrorCode)
                }
            )
        }
        val enc = cipher.encrypt(arr.toString().toByteArray(Charsets.UTF_8))
        context.walletSessionDataStore.edit { prefs ->
            prefs[KEY_FINALIZATION_CT] = enc.ciphertextBase64
            prefs[KEY_FINALIZATION_IV] = enc.ivBase64
            prefs[KEY_FINALIZATION_ALIAS] = enc.keyAlias
        }
    }

    override suspend fun readLastKnownAccount(): WalletAccountInfo? {
        val prefs = context.walletSessionDataStore.data.first()
        val raw = decryptString(prefs[KEY_ACCOUNT_CT], prefs[KEY_ACCOUNT_IV], prefs[KEY_ACCOUNT_ALIAS])
            ?: return null
        return try {
            val obj = JSONObject(raw)
            WalletAccountInfo(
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
        } catch (_: Throwable) {
            null
        }
    }

    override suspend fun saveLastKnownAccount(account: WalletAccountInfo) {
        val json = JSONObject().apply {
            put("user_id", account.userId)
            put("coin_balance", account.coinBalance)
            put("reserved_balance", account.reservedBalance)
            put("subscription_status", account.subscriptionStatus.name)
            if (!account.subscriptionStart.isNullOrBlank()) put("subscription_start", account.subscriptionStart)
            if (!account.subscriptionEnd.isNullOrBlank()) put("subscription_end", account.subscriptionEnd)
            put("unlimited_builds", account.unlimitedBuilds)
            if (!account.accountCreationDate.isNullOrBlank()) put("account_creation_date", account.accountCreationDate)
            if (!account.updatedAt.isNullOrBlank()) put("updated_at", account.updatedAt)
        }.toString()
        val enc = cipher.encrypt(json.toByteArray(Charsets.UTF_8))
        context.walletSessionDataStore.edit { prefs ->
            prefs[KEY_ACCOUNT_CT] = enc.ciphertextBase64
            prefs[KEY_ACCOUNT_IV] = enc.ivBase64
            prefs[KEY_ACCOUNT_ALIAS] = enc.keyAlias
        }
    }

    private fun decryptString(ct: String?, iv: String?, alias: String?): String? {
        if (ct.isNullOrBlank() || iv.isNullOrBlank() || alias.isNullOrBlank()) return null
        return try {
            val plain = cipher.decrypt(EncryptedPayload(ivBase64 = iv, ciphertextBase64 = ct, keyAlias = alias))
            String(plain, Charsets.UTF_8)
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        const val WALLET_KEY_ALIAS = "barnamehsaz_wallet_session_v1"
        private val KEY_SESSION_CT = stringPreferencesKey("session_ct")
        private val KEY_SESSION_IV = stringPreferencesKey("session_iv")
        private val KEY_SESSION_ALIAS = stringPreferencesKey("session_alias")
        private val KEY_PENDING_CT = stringPreferencesKey("pending_ct")
        private val KEY_PENDING_IV = stringPreferencesKey("pending_iv")
        private val KEY_PENDING_ALIAS = stringPreferencesKey("pending_alias")
        private val KEY_FINALIZATION_CT = stringPreferencesKey("build_finalization_ct")
        private val KEY_FINALIZATION_IV = stringPreferencesKey("build_finalization_iv")
        private val KEY_FINALIZATION_ALIAS = stringPreferencesKey("build_finalization_alias")
        private val KEY_ACCOUNT_CT = stringPreferencesKey("account_ct")
        private val KEY_ACCOUNT_IV = stringPreferencesKey("account_iv")
        private val KEY_ACCOUNT_ALIAS = stringPreferencesKey("account_alias")

        @Suppress("unused")
        private fun sanityCheckBase64(s: String): Boolean = runCatching {
            Base64.decode(s, Base64.NO_WRAP).isNotEmpty()
        }.getOrDefault(false)
    }
}
