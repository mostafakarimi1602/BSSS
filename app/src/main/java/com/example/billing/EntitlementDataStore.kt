package com.example.billing

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import java.security.MessageDigest

private val Context.barnamehEntitlementDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "barnamehsaz_billing_entitlement"
)

interface EntitlementStorage {
    suspend fun readVipEnvelope(): String?
    suspend fun writeVipEnvelope(envelopeJson: String)
    suspend fun clearVipEnvelope()
    suspend fun readFreeExportEnvelope(): String?
    suspend fun writeFreeExportEnvelope(envelopeJson: String)
    suspend fun readServerEntitlementEnvelope(): String? = null
    suspend fun writeServerEntitlementEnvelope(envelopeJson: String) {}
    suspend fun clearServerEntitlementEnvelope() {}
    suspend fun readPendingPurchaseEnvelope(): String? = null
    suspend fun writePendingPurchaseEnvelope(envelopeJson: String) {}
    suspend fun clearPendingPurchaseEnvelope() {}
}

/**
 * Dedicated DataStore backing protected entitlement envelopes.
 * Deliberately separated from app settings (`barnamehsaz_settings`) and project backups.
 */
class DataStoreEntitlementStorage(
    private val context: Context
) : EntitlementStorage {

    private object Keys {
        val VIP_ENVELOPE = stringPreferencesKey("vip_entitlement_envelope_v1")
        val FREE_EXPORT_ENVELOPE = stringPreferencesKey("free_export_envelope_v1")
        val SERVER_ENTITLEMENT_ENVELOPE = stringPreferencesKey("server_signed_entitlement_v1")
        val PENDING_PURCHASE_ENVELOPE = stringPreferencesKey("pending_purchase_verification_v1")
    }

    private val store: DataStore<Preferences>
        get() = context.applicationContext.barnamehEntitlementDataStore

    override suspend fun readVipEnvelope(): String? =
        store.data.first()[Keys.VIP_ENVELOPE]

    override suspend fun writeVipEnvelope(envelopeJson: String) {
        store.edit { prefs ->
            prefs[Keys.VIP_ENVELOPE] = envelopeJson
        }
    }

    override suspend fun clearVipEnvelope() {
        store.edit { prefs ->
            prefs.remove(Keys.VIP_ENVELOPE)
        }
    }

    override suspend fun readFreeExportEnvelope(): String? =
        store.data.first()[Keys.FREE_EXPORT_ENVELOPE]

    override suspend fun writeFreeExportEnvelope(envelopeJson: String) {
        store.edit { prefs ->
            prefs[Keys.FREE_EXPORT_ENVELOPE] = envelopeJson
        }
    }

    override suspend fun readServerEntitlementEnvelope(): String? =
        store.data.first()[Keys.SERVER_ENTITLEMENT_ENVELOPE]

    override suspend fun writeServerEntitlementEnvelope(envelopeJson: String) {
        store.edit { prefs ->
            prefs[Keys.SERVER_ENTITLEMENT_ENVELOPE] = envelopeJson
        }
    }

    override suspend fun clearServerEntitlementEnvelope() {
        store.edit { prefs ->
            prefs.remove(Keys.SERVER_ENTITLEMENT_ENVELOPE)
        }
    }

    override suspend fun readPendingPurchaseEnvelope(): String? =
        store.data.first()[Keys.PENDING_PURCHASE_ENVELOPE]

    override suspend fun writePendingPurchaseEnvelope(envelopeJson: String) {
        store.edit { prefs ->
            prefs[Keys.PENDING_PURCHASE_ENVELOPE] = envelopeJson
        }
    }

    override suspend fun clearPendingPurchaseEnvelope() {
        store.edit { prefs ->
            prefs.remove(Keys.PENDING_PURCHASE_ENVELOPE)
        }
    }
}

sealed interface CachedRecordReadResult<out T> {
    data object Missing : CachedRecordReadResult<Nothing>
    data class Valid<T>(val data: T) : CachedRecordReadResult<T>
    data object Corrupted : CachedRecordReadResult<Nothing>
    data object KeystoreUnavailable : CachedRecordReadResult<Nothing>
}

/**
 * Serializes and encrypts/decrypts VIP and free-export records using [EntitlementCipher].
 * Never writes a plain Boolean `isVip` flag.
 */
class ProtectedEntitlementCodec(
    private val cipher: EntitlementCipher,
    private val expectedPackageName: String
) {
    fun encodeVipRecord(verified: VerifiedVipPurchase): String {
        val plainJson = JSONObject().apply {
            put("v", SCHEMA_VERSION)
            put("sku", verified.sku)
            put("orderId", verified.orderId)
            put("packageName", verified.packageName)
            put("purchaseTimeMillis", verified.purchaseTimeMillis)
            put("verifiedAtEpochMillis", verified.verifiedAtEpochMillis)
            put("storeSource", verified.storeSource)
        }.toString()
        val encrypted = cipher.encrypt(plainJson.toByteArray(Charsets.UTF_8))
        return wrapEnvelope(encrypted)
    }

    fun decodeVipRecord(envelopeJson: String?): CachedRecordReadResult<VerifiedVipPurchase> {
        if (envelopeJson.isNullOrBlank()) return CachedRecordReadResult.Missing
        val encrypted = unwrapEnvelope(envelopeJson) ?: return CachedRecordReadResult.Corrupted
        val plainBytes = try {
            cipher.decrypt(encrypted)
        } catch (_: KeystoreUnavailableException) {
            return CachedRecordReadResult.KeystoreUnavailable
        } catch (_: Throwable) {
            return CachedRecordReadResult.Corrupted
        }
        return try {
            val obj = JSONObject(String(plainBytes, Charsets.UTF_8))
            val version = obj.optInt("v", -1)
            val sku = obj.optString("sku", "")
            val pkg = obj.optString("packageName", "")
            val source = obj.optString("storeSource", "")
            val verifiedAt = obj.optLong("verifiedAtEpochMillis", -1L)
            if (version != SCHEMA_VERSION ||
                sku != BARNAMEHSAZ_VIP_SKU ||
                source != MYKET_STORE_SOURCE ||
                verifiedAt <= 0L ||
                (expectedPackageName.isNotBlank() && pkg.isNotBlank() && pkg != expectedPackageName)
            ) {
                CachedRecordReadResult.Corrupted
            } else {
                CachedRecordReadResult.Valid(
                    VerifiedVipPurchase(
                        sku = sku,
                        orderId = obj.optString("orderId", ""),
                        packageName = pkg,
                        purchaseTimeMillis = obj.optLong("purchaseTimeMillis", 0L),
                        verifiedAtEpochMillis = verifiedAt,
                        storeSource = source
                    )
                )
            }
        } catch (_: Throwable) {
            CachedRecordReadResult.Corrupted
        }
    }

    fun encodeFreeExportRecord(usedCount: Int, updatedAtEpochMillis: Long): String {
        val plainJson = JSONObject().apply {
            put("v", SCHEMA_VERSION)
            put("used", usedCount.coerceAtLeast(0))
            put("updatedAt", updatedAtEpochMillis)
        }.toString()
        val encrypted = cipher.encrypt(plainJson.toByteArray(Charsets.UTF_8))
        return wrapEnvelope(encrypted)
    }

    fun decodeFreeExportRecord(envelopeJson: String?): CachedRecordReadResult<Int> {
        if (envelopeJson.isNullOrBlank()) return CachedRecordReadResult.Missing
        val encrypted = unwrapEnvelope(envelopeJson) ?: return CachedRecordReadResult.Corrupted
        val plainBytes = try {
            cipher.decrypt(encrypted)
        } catch (_: KeystoreUnavailableException) {
            return CachedRecordReadResult.KeystoreUnavailable
        } catch (_: Throwable) {
            return CachedRecordReadResult.Corrupted
        }
        return try {
            val obj = JSONObject(String(plainBytes, Charsets.UTF_8))
            val version = obj.optInt("v", -1)
            val used = obj.optInt("used", -1)
            if (version != SCHEMA_VERSION || used < 0) {
                CachedRecordReadResult.Corrupted
            } else {
                CachedRecordReadResult.Valid(used)
            }
        } catch (_: Throwable) {
            CachedRecordReadResult.Corrupted
        }
    }

    fun encodeServerEntitlement(
        signedEnvelope: SignedEntitlementEnvelope,
        orderIdRedacted: String?,
        verifiedAtEpochMillis: Long
    ): String {
        val plainJson = JSONObject().apply {
            put("v", SCHEMA_VERSION)
            put("envelope", signedEnvelope.toJsonObject())
            put("orderIdRedacted", orderIdRedacted.orEmpty())
            put("verifiedAtEpochMillis", verifiedAtEpochMillis)
        }.toString()
        return wrapEnvelope(cipher.encrypt(plainJson.toByteArray(Charsets.UTF_8)))
    }

    data class StoredServerEntitlement(
        val envelope: SignedEntitlementEnvelope,
        val orderIdRedacted: String?,
        val verifiedAtEpochMillis: Long
    )

    fun decodeServerEntitlement(envelopeJson: String?): CachedRecordReadResult<StoredServerEntitlement> {
        if (envelopeJson.isNullOrBlank()) return CachedRecordReadResult.Missing
        val encrypted = unwrapEnvelope(envelopeJson) ?: return CachedRecordReadResult.Corrupted
        val plainBytes = try {
            cipher.decrypt(encrypted)
        } catch (_: KeystoreUnavailableException) {
            return CachedRecordReadResult.KeystoreUnavailable
        } catch (_: Throwable) {
            return CachedRecordReadResult.Corrupted
        }
        return try {
            val obj = JSONObject(String(plainBytes, Charsets.UTF_8))
            if (obj.optInt("v", -1) != SCHEMA_VERSION) return CachedRecordReadResult.Corrupted
            val innerObj = obj.optJSONObject("envelope") ?: return CachedRecordReadResult.Corrupted
            val parsedEnv = SignedEntitlementEnvelope.fromJsonObject(innerObj)
                ?: return CachedRecordReadResult.Corrupted
            val verifiedAt = obj.optLong("verifiedAtEpochMillis", -1L)
            if (verifiedAt <= 0L) return CachedRecordReadResult.Corrupted
            CachedRecordReadResult.Valid(
                StoredServerEntitlement(
                    envelope = parsedEnv,
                    orderIdRedacted = obj.optString("orderIdRedacted", "").ifBlank { null },
                    verifiedAtEpochMillis = verifiedAt
                )
            )
        } catch (_: Throwable) {
            CachedRecordReadResult.Corrupted
        }
    }

    fun encodePendingPurchase(pending: PendingPurchaseVerification): String {
        val plainJson = JSONObject().apply {
            put("v", SCHEMA_VERSION)
            put("originalJson", pending.originalJson)
            put("signature", pending.signature)
            put("itemType", pending.itemType)
            put("packageName", pending.packageName)
            put("productId", pending.productId)
            put("orderId", pending.orderId)
            put("challenge", pending.challenge ?: JSONObject.NULL)
            put("createdAtEpochMillis", pending.createdAtEpochMillis)
        }.toString()
        return wrapEnvelope(cipher.encrypt(plainJson.toByteArray(Charsets.UTF_8)))
    }

    fun decodePendingPurchase(envelopeJson: String?): CachedRecordReadResult<PendingPurchaseVerification> {
        if (envelopeJson.isNullOrBlank()) return CachedRecordReadResult.Missing
        val encrypted = unwrapEnvelope(envelopeJson) ?: return CachedRecordReadResult.Corrupted
        val plainBytes = try {
            cipher.decrypt(encrypted)
        } catch (_: KeystoreUnavailableException) {
            return CachedRecordReadResult.KeystoreUnavailable
        } catch (_: Throwable) {
            return CachedRecordReadResult.Corrupted
        }
        return try {
            val obj = JSONObject(String(plainBytes, Charsets.UTF_8))
            if (obj.optInt("v", -1) != SCHEMA_VERSION) return CachedRecordReadResult.Corrupted
            val originalJson = obj.optString("originalJson", "")
            val signature = obj.optString("signature", "")
            val productId = obj.optString("productId", "")
            if (originalJson.isBlank() || signature.isBlank() || productId != BARNAMEHSAZ_VIP_SKU) {
                return CachedRecordReadResult.Corrupted
            }
            CachedRecordReadResult.Valid(
                PendingPurchaseVerification(
                    originalJson = originalJson,
                    signature = signature,
                    itemType = obj.optString("itemType", MYKET_ITEM_TYPE_INAPP),
                    packageName = obj.optString("packageName", ""),
                    productId = productId,
                    orderId = obj.optString("orderId", ""),
                    challenge = if (obj.isNull("challenge")) null else obj.optString("challenge", "").ifBlank { null },
                    createdAtEpochMillis = obj.optLong("createdAtEpochMillis", 0L)
                )
            )
        } catch (_: Throwable) {
            CachedRecordReadResult.Corrupted
        }
    }

    private fun wrapEnvelope(payload: EncryptedPayload): String {
        val digest = computeEnvelopeDigest(payload.keyAlias, payload.ivBase64, payload.ciphertextBase64)
        return JSONObject().apply {
            put("v", SCHEMA_VERSION)
            put("alias", payload.keyAlias)
            put("iv", payload.ivBase64)
            put("ct", payload.ciphertextBase64)
            put("mac", digest)
        }.toString()
    }

    private fun unwrapEnvelope(raw: String): EncryptedPayload? {
        return try {
            val obj = JSONObject(raw)
            if (obj.optInt("v", -1) != SCHEMA_VERSION) return null
            val alias = obj.optString("alias", "")
            val iv = obj.optString("iv", "")
            val ct = obj.optString("ct", "")
            val mac = obj.optString("mac", "")
            if (alias.isBlank() || iv.isBlank() || ct.isBlank() || mac.isBlank()) return null
            val expectedMac = computeEnvelopeDigest(alias, iv, ct)
            if (!MessageDigest.isEqual(
                    mac.toByteArray(Charsets.UTF_8),
                    expectedMac.toByteArray(Charsets.UTF_8)
                )
            ) {
                return null
            }
            EncryptedPayload(
                ivBase64 = iv,
                ciphertextBase64 = ct,
                keyAlias = alias
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun computeEnvelopeDigest(alias: String, iv: String, ct: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val input = "$SCHEMA_VERSION|$alias|$iv|$ct".toByteArray(Charsets.UTF_8)
        return digest.digest(input).joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val SCHEMA_VERSION = 1
    }
}
