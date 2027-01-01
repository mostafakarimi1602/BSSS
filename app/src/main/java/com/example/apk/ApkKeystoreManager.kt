package com.example.apk

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class LoadedSigningIdentity(
    val info: SigningIdentityInfo,
    val privateKey: PrivateKey,
    val certificate: X509Certificate
)

class SigningIdentityExistsException(message: String) : IOException(message)
class InvalidKeyBackupException(message: String) : IOException(message)

/**
 * Manages persistent per-project PKCS#12 signing identities in private internal storage.
 * Passwords are randomly generated and encrypted via AndroidKeyStore AES-256-GCM
 * (with a clearly marked private-file fallback solely for JVM unit test environments
 * where AndroidKeyStore is unavailable).
 * Private keys and passwords are NEVER logged or stored inside public project folders or .bsz backups.
 */
class ApkKeystoreManager(context: Context) {

    private val signingDir = File(context.applicationContext.filesDir, SIGNING_DIR_NAME)

    fun getIdentityInfo(projectId: Long): SigningIdentityInfo? {
        val ksFile = keystoreFile(projectId)
        val passFile = passwordFile(projectId)
        if (!ksFile.exists() || !passFile.exists()) return null
        return try {
            val loaded = loadExisting(projectId)
            loaded.info
        } catch (_: Throwable) {
            null
        }
    }

    @Synchronized
    fun getOrCreateIdentity(projectId: Long, appName: String): LoadedSigningIdentity {
        val ksFile = keystoreFile(projectId)
        val passFile = passwordFile(projectId)
        if (ksFile.exists() && passFile.exists()) {
            return loadExisting(projectId)
        }
        return createNewIdentity(projectId, appName)
    }

    @Synchronized
    private fun createNewIdentity(projectId: Long, appName: String): LoadedSigningIdentity {
        signingDir.mkdirs()
        val alias = keyAlias(projectId)
        val passwordChars = generateRandomPassword()

        val keyGen = KeyPairGenerator.getInstance("RSA").apply {
            initialize(RSA_KEY_BITS, SecureRandom())
        }
        val keyPair = keyGen.generateKeyPair()
        val cert = DerEncoder.generateSelfSignedCertificate(
            keyPair = keyPair,
            commonName = appName.ifBlank { "BarnamehSaz App" },
            organization = "BarnamehSaz",
            validYears = CERT_VALIDITY_YEARS
        )

        val ks = KeyStore.getInstance(KEYSTORE_TYPE).apply {
            load(null, passwordChars)
            setKeyEntry(alias, keyPair.private, passwordChars, arrayOf(cert))
        }

        val tmpKs = File(signingDir, "${projectId}.p12.tmp")
        val tmpPass = File(signingDir, "${projectId}.pass.tmp")
        try {
            tmpKs.outputStream().use { ks.store(it, passwordChars) }
            val (encBytes, modeLabel) = encryptPasswordBytes(
                String(passwordChars).toByteArray(Charsets.UTF_8)
            )
            tmpPass.writeBytes(encBytes)

            commitAtomically(tmpKs, keystoreFile(projectId))
            commitAtomically(tmpPass, passwordFile(projectId))

            val info = buildInfo(projectId, alias, cert, modeLabel)
            return LoadedSigningIdentity(info, keyPair.private, cert)
        } catch (t: Throwable) {
            tmpKs.delete()
            tmpPass.delete()
            throw t
        } finally {
            passwordChars.fill('\u0000')
        }
    }

    private fun loadExisting(projectId: Long): LoadedSigningIdentity {
        val ksFile = keystoreFile(projectId)
        val passFile = passwordFile(projectId)
        if (!ksFile.exists() || !passFile.exists()) {
            throw IOException("Signing identity does not exist for project $projectId")
        }
        val (passBytes, modeLabel) = decryptPasswordBytes(passFile.readBytes())
        val passwordChars = String(passBytes, Charsets.UTF_8).toCharArray()
        passBytes.fill(0)
        try {
            val ks = KeyStore.getInstance(KEYSTORE_TYPE)
            ksFile.inputStream().use { ks.load(it, passwordChars) }
            val alias = ks.aliases().toList().firstOrNull { ks.isKeyEntry(it) }
                ?: throw IOException("No private key entry found in signing keystore")
            val key = ks.getKey(alias, passwordChars) as? PrivateKey
                ?: throw IOException("Signing key is not a private key")
            val cert = ks.getCertificate(alias) as? X509Certificate
                ?: throw IOException("Signing certificate missing")
            return LoadedSigningIdentity(
                info = buildInfo(projectId, alias, cert, modeLabel),
                privateKey = key,
                certificate = cert
            )
        } finally {
            passwordChars.fill('\u0000')
        }
    }

    /**
     * Exports a password-protected encrypted keystore backup (.bskey) using
     * PBKDF2-HMAC-SHA256 + AES-256-GCM so the developer can safely keep or migrate their signing key.
     */
    fun exportEncryptedBackup(
        projectId: Long,
        passphrase: String,
        outputStream: OutputStream
    ) {
        require(passphrase.length >= MIN_BACKUP_PASSPHRASE_LEN) {
            "گذرواژه پشتیبان کلید باید حداقل $MIN_BACKUP_PASSPHRASE_LEN نویسه باشد."
        }
        val loaded = loadExisting(projectId)
        val innerPass = generateRandomPassword()
        try {
            val exportKs = KeyStore.getInstance(KEYSTORE_TYPE).apply {
                load(null, innerPass)
                setKeyEntry(
                    loaded.info.alias,
                    loaded.privateKey,
                    innerPass,
                    arrayOf(loaded.certificate)
                )
            }
            val ksBytesOut = ByteArrayOutputStream()
            exportKs.store(ksBytesOut, innerPass)
            val ksBytes = ksBytesOut.toByteArray()

            // Pack innerPass length + innerPass UTF-8 + pkcs12 bytes
            val innerPassUtf8 = String(innerPass).toByteArray(Charsets.UTF_8)
            val payload = ByteBuffer.allocate(4 + innerPassUtf8.size + ksBytes.size)
                .putInt(innerPassUtf8.size)
                .put(innerPassUtf8)
                .put(ksBytes)
                .array()

            val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val derivedKey = deriveAesKey(passphrase, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.ENCRYPT_MODE, derivedKey, GCMParameterSpec(128, iv))
            }
            val ciphertext = cipher.doFinal(payload)
            payload.fill(0)
            innerPassUtf8.fill(0)

            outputStream.write(BACKUP_MAGIC)
            outputStream.write(salt)
            outputStream.write(iv)
            outputStream.write(
                ByteBuffer.allocate(4).putInt(ciphertext.size).array()
            )
            outputStream.write(ciphertext)
            outputStream.flush()
        } finally {
            innerPass.fill('\u0000')
        }
    }

    /**
     * Imports a password-protected .bskey signing identity backup.
     * Refuses to silently overwrite an existing identity unless allowOverwrite = true.
     */
    @Synchronized
    fun importEncryptedBackup(
        projectId: Long,
        passphrase: String,
        inputStream: InputStream,
        allowOverwrite: Boolean = false
    ): SigningIdentityInfo {
        if (!allowOverwrite && keystoreFile(projectId).exists()) {
            throw SigningIdentityExistsException(
                "کلید امضای فعلی وجود دارد. برای جایگزینی باید تأیید صریح داده شود."
            )
        }
        val raw = inputStream.readBytes()
        if (raw.size < BACKUP_MAGIC.size + 16 + 12 + 4) {
            throw InvalidKeyBackupException("فایل پشتیبان کلید امضا نامعتبر است.")
        }
        val magic = raw.copyOfRange(0, BACKUP_MAGIC.size)
        if (!magic.contentEquals(BACKUP_MAGIC)) {
            throw InvalidKeyBackupException("قالب فایل پشتیبان کلید امضا پشتیبانی نمی‌شود.")
        }
        val saltStart = BACKUP_MAGIC.size
        val salt = raw.copyOfRange(saltStart, saltStart + 16)
        val ivStart = saltStart + 16
        val iv = raw.copyOfRange(ivStart, ivStart + 12)
        val lenStart = ivStart + 12
        val cipherLen = ByteBuffer.wrap(raw, lenStart, 4).int
        val cipherStart = lenStart + 4
        if (cipherLen <= 0 || cipherStart + cipherLen > raw.size) {
            throw InvalidKeyBackupException("ساختار فایل پشتیبان کلید آسیب دیده است.")
        }
        val ciphertext = raw.copyOfRange(cipherStart, cipherStart + cipherLen)

        val payload = try {
            val derivedKey = deriveAesKey(passphrase, salt)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, derivedKey, GCMParameterSpec(128, iv))
            }
            cipher.doFinal(ciphertext)
        } catch (_: Throwable) {
            throw InvalidKeyBackupException("گذرواژه اشتباه است یا فایل پشتیبان کلید آسیب دیده است.")
        }

        val pBuf = ByteBuffer.wrap(payload)
        val innerPassLen = pBuf.int
        if (innerPassLen <= 0 || innerPassLen > 256 || 4 + innerPassLen >= payload.size) {
            payload.fill(0)
            throw InvalidKeyBackupException("اطلاعات داخلی کلید امضا نامعتبر است.")
        }
        val innerPassBytes = ByteArray(innerPassLen).also { pBuf.get(it) }
        val ksBytes = ByteArray(payload.size - 4 - innerPassLen).also { pBuf.get(it) }
        payload.fill(0)

        val innerPassChars = String(innerPassBytes, Charsets.UTF_8).toCharArray()
        innerPassBytes.fill(0)
        try {
            val importedKs = KeyStore.getInstance(KEYSTORE_TYPE)
            importedKs.load(ByteArrayInputStream(ksBytes), innerPassChars)
            val alias = importedKs.aliases().toList().firstOrNull { importedKs.isKeyEntry(it) }
                ?: throw InvalidKeyBackupException("کلید خصوصی در فایل پشتیبان یافت نشد.")
            val privKey = importedKs.getKey(alias, innerPassChars) as? PrivateKey
                ?: throw InvalidKeyBackupException("کلید خصوصی نامعتبر است.")
            val cert = importedKs.getCertificate(alias) as? X509Certificate
                ?: throw InvalidKeyBackupException("گواهی امضا در فایل پشتیبان یافت نشد.")

            // Re-encrypt under device's AndroidKeyStore-protected random password
            signingDir.mkdirs()
            val newPass = generateRandomPassword()
            val localKs = KeyStore.getInstance(KEYSTORE_TYPE).apply {
                load(null, newPass)
                setKeyEntry(alias, privKey, newPass, arrayOf(cert))
            }
            val tmpKs = File(signingDir, "${projectId}.p12.imp")
            val tmpPass = File(signingDir, "${projectId}.pass.imp")
            try {
                tmpKs.outputStream().use { localKs.store(it, newPass) }
                val (encBytes, modeLabel) = encryptPasswordBytes(
                    String(newPass).toByteArray(Charsets.UTF_8)
                )
                tmpPass.writeBytes(encBytes)
                commitAtomically(tmpKs, keystoreFile(projectId))
                commitAtomically(tmpPass, passwordFile(projectId))
                return buildInfo(projectId, alias, cert, modeLabel)
            } catch (t: Throwable) {
                tmpKs.delete()
                tmpPass.delete()
                throw t
            } finally {
                newPass.fill('\u0000')
            }
        } finally {
            innerPassChars.fill('\u0000')
        }
    }

    private fun encryptPasswordBytes(plain: ByteArray): Pair<ByteArray, String> {
        val akKey = getOrCreateAndroidKeyStoreKey()
        if (akKey != null) {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.ENCRYPT_MODE, akKey)
            }
            val iv = cipher.iv
            val enc = cipher.doFinal(plain)
            val out = ByteBuffer.allocate(1 + 1 + iv.size + enc.size)
                .put(MODE_ANDROID_KEYSTORE)
                .put(iv.size.toByte())
                .put(iv)
                .put(enc)
                .array()
            return out to PROTECTION_ANDROID_KEYSTORE
        }
        // Fallback solely for local JVM tests where AndroidKeyStore provider is absent
        val fallbackKey = getOrCreateFallbackKey()
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, fallbackKey, GCMParameterSpec(128, iv))
        }
        val enc = cipher.doFinal(plain)
        val out = ByteBuffer.allocate(1 + 1 + iv.size + enc.size)
            .put(MODE_SOFTWARE_FALLBACK)
            .put(iv.size.toByte())
            .put(iv)
            .put(enc)
            .array()
        return out to PROTECTION_SOFTWARE_FALLBACK
    }

    private fun decryptPasswordBytes(blob: ByteArray): Pair<ByteArray, String> {
        val buf = ByteBuffer.wrap(blob)
        val mode = buf.get()
        val ivLen = buf.get().toInt() and 0xFF
        val iv = ByteArray(ivLen).also { buf.get(it) }
        val enc = ByteArray(buf.remaining()).also { buf.get(it) }

        val key: SecretKey
        val modeLabel: String
        if (mode == MODE_ANDROID_KEYSTORE) {
            key = getOrCreateAndroidKeyStoreKey()
                ?: throw IOException("AndroidKeyStore master key unavailable")
            modeLabel = PROTECTION_ANDROID_KEYSTORE
        } else {
            key = getOrCreateFallbackKey()
            modeLabel = PROTECTION_SOFTWARE_FALLBACK
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        }
        return cipher.doFinal(enc) to modeLabel
    }

    private fun getOrCreateAndroidKeyStoreKey(): SecretKey? {
        return try {
            val aks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val existing = aks.getKey(MASTER_KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing

            val keyGen = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                "AndroidKeyStore"
            )
            keyGen.init(
                KeyGenParameterSpec.Builder(
                    MASTER_KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            keyGen.generateKey()
        } catch (_: Throwable) {
            null
        }
    }

    private fun getOrCreateFallbackKey(): SecretKey {
        signingDir.mkdirs()
        val kf = File(signingDir, ".fallback_wrap.key")
        val bytes = if (kf.exists() && kf.length() == 32L) {
            kf.readBytes()
        } else {
            ByteArray(32).also {
                SecureRandom().nextBytes(it)
                kf.writeBytes(it)
            }
        }
        return SecretKeySpec(bytes, "AES")
    }

    private fun deriveAesKey(passphrase: String, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, PBKDF2_ITERATIONS, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val keyBytes = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(keyBytes, "AES")
    }

    private fun buildInfo(
        projectId: Long,
        alias: String,
        cert: X509Certificate,
        protectionMode: String
    ): SigningIdentityInfo = SigningIdentityInfo(
        projectId = projectId,
        alias = alias,
        subjectDn = cert.subjectX500Principal.name,
        sha256Fingerprint = certSha256(cert),
        createdAtEpochMillis = cert.notBefore.time,
        validUntilEpochMillis = cert.notAfter.time,
        storageProtectionMode = protectionMode,
        exists = true
    )

    private fun generateRandomPassword(): CharArray {
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes).toCharArray()
    }

    private fun commitAtomically(tmp: File, dest: File) {
        if (dest.exists()) dest.delete()
        if (!tmp.renameTo(dest)) {
            tmp.copyTo(dest, overwrite = true)
            tmp.delete()
        }
    }

    private fun keystoreFile(projectId: Long) = File(signingDir, "$projectId.p12")
    private fun passwordFile(projectId: Long) = File(signingDir, "$projectId.pass.enc")
    private fun keyAlias(projectId: Long) = "bs_project_$projectId"

    companion object {
        private const val SIGNING_DIR_NAME = "signing"
        private const val KEYSTORE_TYPE = "PKCS12"
        private const val MASTER_KEY_ALIAS = "barnamehsaz_signing_master_v1"
        private const val RSA_KEY_BITS = 2048
        private const val CERT_VALIDITY_YEARS = 25
        private const val PBKDF2_ITERATIONS = 100_000
        const val MIN_BACKUP_PASSPHRASE_LEN = 6
        private const val MODE_ANDROID_KEYSTORE: Byte = 0x01
        private const val MODE_SOFTWARE_FALLBACK: Byte = 0x02
        const val PROTECTION_ANDROID_KEYSTORE = "Android Keystore (AES-256-GCM)"
        const val PROTECTION_SOFTWARE_FALLBACK = "حافظه خصوصی محافظت‌شده برنامه (Fallback JVM)"
        private val BACKUP_MAGIC = "BSKEY1\n".toByteArray(Charsets.US_ASCII)

        fun certSha256(cert: X509Certificate): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(cert.encoded)
            return digest.joinToString(":") { "%02X".format(it) }
        }
    }
}
