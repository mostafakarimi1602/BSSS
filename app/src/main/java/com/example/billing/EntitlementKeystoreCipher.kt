package com.example.billing

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class EncryptedPayload(
    val ivBase64: String,
    val ciphertextBase64: String,
    val keyAlias: String
)

class KeystoreUnavailableException(message: String, cause: Throwable? = null) :
    Exception(message, cause)

interface EntitlementCipher {
    fun encrypt(plainBytes: ByteArray): EncryptedPayload
    fun decrypt(payload: EncryptedPayload): ByteArray
}

/**
 * Android Keystore-backed AES-256-GCM authenticated encryption for locally cached
 * entitlement records. Does NOT use any hardware or device identifiers (IMEI, serial,
 * Android ID, advertising ID), ensuring multi-device restoration works cleanly via Myket.
 */
class AndroidKeystoreEntitlementCipher(
    private val keyAlias: String = DEFAULT_KEY_ALIAS
) : EntitlementCipher {

    override fun encrypt(plainBytes: ByteArray): EncryptedPayload {
        return try {
            val secretKey = getOrCreateSecretKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plainBytes)
            EncryptedPayload(
                ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP),
                ciphertextBase64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP),
                keyAlias = keyAlias
            )
        } catch (t: Throwable) {
            throw KeystoreUnavailableException("Android Keystore encryption unavailable", t)
        }
    }

    override fun decrypt(payload: EncryptedPayload): ByteArray {
        return try {
            if (payload.keyAlias != keyAlias) {
                throw KeystoreUnavailableException("Unexpected key alias")
            }
            val secretKey = getExistingSecretKey()
                ?: throw KeystoreUnavailableException("Entitlement Keystore key missing")
            val iv = Base64.decode(payload.ivBase64, Base64.NO_WRAP)
            val ciphertext = Base64.decode(payload.ciphertextBase64, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val spec = GCMParameterSpec(GCM_TAG_BITS, iv)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, spec)
            cipher.doFinal(ciphertext)
        } catch (e: KeystoreUnavailableException) {
            throw e
        } catch (t: Throwable) {
            throw KeystoreUnavailableException("Android Keystore decryption failed", t)
        }
    }

    private fun getExistingSecretKey(): SecretKey? {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return ks.getKey(keyAlias, null) as? SecretKey
    }

    private fun getOrCreateSecretKey(): SecretKey {
        getExistingSecretKey()?.let { return it }
        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(AES_KEY_BITS)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    companion object {
        const val DEFAULT_KEY_ALIAS = "barnamehsaz_vip_entitlement_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val AES_KEY_BITS = 256
        private const val GCM_TAG_BITS = 128
    }
}
