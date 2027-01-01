package com.example.apk

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyPair
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Minimal pure-JDK ASN.1 DER encoder generating genuine X.509 v3 self-signed
 * certificates and detached PKCS#7/CMS SignedData blobs (for APK v1 JAR signing)
 * with zero external dependencies.
 */
object DerEncoder {
    private val OID_RSA_ENCRYPTION = intArrayOf(1, 2, 840, 113549, 1, 1, 1)
    private val OID_SHA256_WITH_RSA = intArrayOf(1, 2, 840, 113549, 1, 1, 11)
    private val OID_SHA256 = intArrayOf(2, 16, 840, 1, 101, 3, 4, 2, 1)
    private val OID_COMMON_NAME = intArrayOf(2, 5, 4, 3)
    private val OID_ORG_NAME = intArrayOf(2, 5, 4, 10)
    private val OID_BASIC_CONSTRAINTS = intArrayOf(2, 5, 29, 19)
    private val OID_KEY_USAGE = intArrayOf(2, 5, 29, 15)
    private val OID_DATA = intArrayOf(1, 2, 840, 113549, 1, 7, 1)
    private val OID_SIGNED_DATA = intArrayOf(1, 2, 840, 113549, 1, 7, 2)

    fun generateSelfSignedCertificate(
        keyPair: KeyPair,
        commonName: String,
        organization: String = "BarnamehSaz",
        validYears: Int = 25
    ): X509Certificate {
        val now = Date()
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            time = now
            add(Calendar.MINUTE, -5)
        }
        val notBefore = cal.time
        val endCal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            time = now
            add(Calendar.YEAR, validYears.coerceIn(1, 30))
        }
        val notAfter = endCal.time

        val serialBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        serialBytes[0] = (serialBytes[0].toInt() and 0x7F).toByte()
        if (serialBytes[0].toInt() == 0) serialBytes[0] = 0x01
        val serial = BigInteger(1, serialBytes)

        val safeCn = commonName.trim().ifBlank { "BarnamehSaz App" }.take(64)
        val safeOrg = organization.trim().ifBlank { "BarnamehSaz" }.take(64)
        val subjectName = buildRdnSequence(safeCn, safeOrg)

        val sha256WithRsaAlgId = seq(oid(OID_SHA256_WITH_RSA), nullVal())

        val basicConstraints = seq(
            oid(OID_BASIC_CONSTRAINTS),
            boolTrue(),
            octetString(seq()) // CA = false
        )
        val keyUsage = seq(
            oid(OID_KEY_USAGE),
            boolTrue(),
            octetString(bitString(byteArrayOf(0x80.toByte()), 7)) // digitalSignature
        )
        val extensions = contextExplicit(3, seq(basicConstraints, keyUsage))

        val tbs = seq(
            contextExplicit(0, integer(BigInteger.valueOf(2))), // v3
            integer(serial),
            sha256WithRsaAlgId,
            subjectName, // issuer
            seq(encodeAsn1Time(notBefore), encodeAsn1Time(notAfter)),
            subjectName, // subject
            keyPair.public.encoded, // SubjectPublicKeyInfo (already DER)
            extensions
        )

        val sig = Signature.getInstance("SHA256withRSA").apply {
            initSign(keyPair.private)
            update(tbs)
        }.sign()

        val certDer = seq(
            tbs,
            sha256WithRsaAlgId,
            bitString(sig, 0)
        )

        val factory = CertificateFactory.getInstance("X.509")
        return factory.generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate
    }

    /**
     * Generates detached CMS / PKCS#7 SignedData DER bytes for META-INF/CERT.RSA.
     */
    fun buildPkcs7SignedData(
        sfBytes: ByteArray,
        cert: X509Certificate,
        privateKey: PrivateKey
    ): ByteArray {
        val signatureBytes = Signature.getInstance("SHA256withRSA").apply {
            initSign(privateKey)
            update(sfBytes)
        }.sign()

        val sha256AlgId = seq(oid(OID_SHA256), nullVal())
        val rsaSigAlgId = seq(oid(OID_RSA_ENCRYPTION), nullVal())

        val issuerDer = cert.issuerX500Principal.encoded
        val issuerAndSerial = seq(issuerDer, integer(cert.serialNumber))

        val signerInfo = seq(
            integer(BigInteger.ONE), // version 1 (issuerAndSerialNumber)
            issuerAndSerial,
            sha256AlgId,
            rsaSigAlgId,
            octetString(signatureBytes)
        )

        val contentInfoData = seq(oid(OID_DATA)) // detached content

        val signedData = seq(
            integer(BigInteger.ONE), // version 1
            set(sha256AlgId),
            contentInfoData,
            contextImplicit(0, cert.encoded),
            set(signerInfo)
        )

        return seq(
            oid(OID_SIGNED_DATA),
            contextExplicit(0, signedData)
        )
    }

    private fun buildRdnSequence(cn: String, org: String): ByteArray {
        val cnAttr = set(seq(oid(OID_COMMON_NAME), utf8String(cn)))
        val orgAttr = set(seq(oid(OID_ORG_NAME), utf8String(org)))
        return seq(orgAttr, cnAttr)
    }

    private fun encodeAsn1Time(date: Date): ByteArray {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { time = date }
        val year = cal.get(Calendar.YEAR)
        return if (year in 1950..2049) {
            val fmt = SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            tlv(0x17, fmt.format(date).toByteArray(Charsets.US_ASCII))
        } else {
            val fmt = SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            tlv(0x18, fmt.format(date).toByteArray(Charsets.US_ASCII))
        }
    }

    fun seq(vararg items: ByteArray): ByteArray = tlv(0x30, concat(*items))
    fun set(vararg items: ByteArray): ByteArray = tlv(0x31, concat(*items))
    fun nullVal(): ByteArray = byteArrayOf(0x05, 0x00)
    fun boolTrue(): ByteArray = byteArrayOf(0x01, 0x01, 0xFF.toByte())
    fun octetString(data: ByteArray): ByteArray = tlv(0x04, data)
    fun utf8String(text: String): ByteArray = tlv(0x0C, text.toByteArray(Charsets.UTF_8))
    fun contextExplicit(tagNumber: Int, data: ByteArray): ByteArray = tlv(0xA0 or tagNumber, data)
    fun contextImplicit(tagNumber: Int, data: ByteArray): ByteArray = tlv(0xA0 or tagNumber, data)

    fun integer(value: BigInteger): ByteArray = tlv(0x02, value.toByteArray())

    fun bitString(data: ByteArray, unusedBits: Int): ByteArray {
        val payload = ByteArray(data.size + 1)
        payload[0] = unusedBits.toByte()
        System.arraycopy(data, 0, payload, 1, data.size)
        return tlv(0x03, payload)
    }

    fun oid(components: IntArray): ByteArray {
        require(components.size >= 2)
        val out = ByteArrayOutputStream()
        out.write(components[0] * 40 + components[1])
        for (i in 2 until components.size) {
            var v = components[i]
            val stack = ByteArray(5)
            var idx = 0
            stack[idx++] = (v and 0x7F).toByte()
            v = v ushr 7
            while (v > 0) {
                stack[idx++] = ((v and 0x7F) or 0x80).toByte()
                v = v ushr 7
            }
            for (j in idx - 1 downTo 0) {
                out.write(stack[j].toInt())
            }
        }
        return tlv(0x06, out.toByteArray())
    }

    private fun tlv(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(content.size + 6)
        out.write(tag)
        writeLength(out, content.size)
        out.write(content)
        return out.toByteArray()
    }

    private fun writeLength(out: ByteArrayOutputStream, len: Int) {
        if (len < 0x80) {
            out.write(len)
        } else if (len <= 0xFF) {
            out.write(0x81)
            out.write(len)
        } else if (len <= 0xFFFF) {
            out.write(0x82)
            out.write((len shr 8) and 0xFF)
            out.write(len and 0xFF)
        } else {
            out.write(0x83)
            out.write((len shr 16) and 0xFF)
            out.write((len shr 8) and 0xFF)
            out.write(len and 0xFF)
        }
    }

    private fun concat(vararg parts: ByteArray): ByteArray {
        val total = parts.sumOf { it.size }
        val result = ByteArray(total)
        var pos = 0
        for (p in parts) {
            System.arraycopy(p, 0, result, pos, p.size)
            pos += p.size
        }
        return result
    }
}
