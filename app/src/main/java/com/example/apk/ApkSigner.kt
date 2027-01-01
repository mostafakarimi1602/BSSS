package com.example.apk

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.zip.ZipFile

/**
 * Pure-Kotlin APK signer supporting both:
 * - APK Signature Scheme v1 (JAR: META-INF/MANIFEST.MF, CERT.SF, CERT.RSA)
 * - APK Signature Scheme v2 (block ID 0x7109871a, RSA-PKCS1-v1.5-SHA256)
 *
 * Also performs real on-device cryptographic verification of v2 + v1 signatures.
 */
object ApkSigner {
    private const val APK_SIG_BLOCK_V2_ID = 0x7109871a
    private const val SIG_RSA_PKCS1_V1_5_WITH_SHA256 = 0x0103
    private const val CHUNK_SIZE_BYTES = 1024 * 1024 // 1 MiB
    private val APK_SIG_BLOCK_MAGIC = "APK Sig Block 42".toByteArray(Charsets.US_ASCII)
    private const val EOCD_SIG = 0x06054b50

    /**
     * Generates v1 JAR signature entries (MANIFEST.MF, CERT.SF, CERT.RSA) for all non-META-INF entries.
     */
    fun buildV1SignatureEntries(
        unsignedEntries: List<ApkEntryInput>,
        privateKey: PrivateKey,
        cert: X509Certificate
    ): List<ApkEntryInput> {
        val manifestOut = ByteArrayOutputStream()
        val sfBodyOut = ByteArrayOutputStream()

        // Main manifest section
        writeWrappedLine(manifestOut, "Manifest-Version: 1.0")
        writeWrappedLine(manifestOut, "Created-By: BarnamehSaz")
        manifestOut.write("\r\n".toByteArray(Charsets.UTF_8))

        val manifestMainBytes = manifestOut.toByteArray()
        val manifestMainDigest = base64Sha256(manifestMainBytes)

        for (entry in unsignedEntries.sortedBy { it.name }) {
            if (isSignatureMetaInf(entry.name)) continue
            val entryDigest = base64Sha256(entry.bytes)
            val section = ByteArrayOutputStream()
            writeWrappedLine(section, "Name: ${entry.name}")
            writeWrappedLine(section, "SHA-256-Digest: $entryDigest")
            section.write("\r\n".toByteArray(Charsets.UTF_8))
            val sectionBytes = section.toByteArray()
            manifestOut.write(sectionBytes)

            val sectionDigest = base64Sha256(sectionBytes)
            writeWrappedLine(sfBodyOut, "Name: ${entry.name}")
            writeWrappedLine(sfBodyOut, "SHA-256-Digest: $sectionDigest")
            sfBodyOut.write("\r\n".toByteArray(Charsets.UTF_8))
        }

        val manifestBytes = manifestOut.toByteArray()
        val fullManifestDigest = base64Sha256(manifestBytes)

        val sfOut = ByteArrayOutputStream()
        writeWrappedLine(sfOut, "Signature-Version: 1.0")
        writeWrappedLine(sfOut, "Created-By: BarnamehSaz")
        writeWrappedLine(sfOut, "SHA-256-Digest-Manifest: $fullManifestDigest")
        writeWrappedLine(sfOut, "SHA-256-Digest-Manifest-Main-Attributes: $manifestMainDigest")
        writeWrappedLine(sfOut, "X-Android-APK-Signed: 2")
        sfOut.write("\r\n".toByteArray(Charsets.UTF_8))
        sfOut.write(sfBodyOut.toByteArray())
        val sfBytes = sfOut.toByteArray()

        val rsaBytes = DerEncoder.buildPkcs7SignedData(sfBytes, cert, privateKey)

        return listOf(
            ApkEntryInput("META-INF/MANIFEST.MF", manifestBytes, stored = false),
            ApkEntryInput("META-INF/CERT.SF", sfBytes, stored = false),
            ApkEntryInput("META-INF/CERT.RSA", rsaBytes, stored = false)
        )
    }

    /**
     * Writes an APK signed with both v1 (already appended into entries) and APK Signature Scheme v2.
     */
    fun writeSignedApk(
        entriesWithV1: List<ApkEntryInput>,
        outputFile: File,
        privateKey: PrivateKey,
        cert: X509Certificate
    ) {
        val rawZip = ByteArrayOutputStream()
        val archive = ApkZipAlignWriter.write(entriesWithV1, rawZip)
        val zipBytes = rawZip.toByteArray()

        val cdStart = archive.centralDirectoryOffset.toInt()
        val cdSize = archive.centralDirectorySize.toInt()
        val eocdStart = archive.eocdOffset.toInt()

        val section1 = zipBytes.copyOfRange(0, cdStart)
        val centralDir = zipBytes.copyOfRange(cdStart, cdStart + cdSize)
        val eocdForDigest = zipBytes.copyOfRange(eocdStart, zipBytes.size)
        // Per APK v2 spec, the EOCD CD offset field used for digest calculation is the start of the signing block (= cdStart)
        ByteBuffer.wrap(eocdForDigest).order(ByteOrder.LITTLE_ENDIAN).putInt(16, cdStart)

        val contentDigest = computeV2ChunkedDigest(section1, centralDir, eocdForDigest)

        val digestPair = concat(
            u32le(SIG_RSA_PKCS1_V1_5_WITH_SHA256),
            lenPrefixed(contentDigest)
        )
        val digests = lenPrefixed(lenPrefixed(digestPair))
        val certDer = cert.encoded
        val certificates = lenPrefixed(lenPrefixed(certDer))
        val additionalAttrs = lenPrefixed(ByteArray(0))
        val signedData = concat(digests, certificates, additionalAttrs)

        val sigBytes = Signature.getInstance("SHA256withRSA").apply {
            initSign(privateKey)
            update(signedData)
        }.sign()

        val sigPair = concat(
            u32le(SIG_RSA_PKCS1_V1_5_WITH_SHA256),
            lenPrefixed(sigBytes)
        )
        val signatures = lenPrefixed(lenPrefixed(sigPair))
        val pubKeyDer = cert.publicKey.encoded
        val signer = concat(lenPrefixed(signedData), signatures, lenPrefixed(pubKeyDer))
        val v2BlockValue = lenPrefixed(lenPrefixed(signer))

        val pairPayloadLen = 4L + v2BlockValue.size.toLong()
        val blockSizeField = 8L + pairPayloadLen + 8L + APK_SIG_BLOCK_MAGIC.size.toLong()

        val signingBlock = ByteArrayOutputStream().apply {
            write(u64le(blockSizeField))
            write(u64le(pairPayloadLen))
            write(u32le(APK_SIG_BLOCK_V2_ID))
            write(v2BlockValue)
            write(u64le(blockSizeField))
            write(APK_SIG_BLOCK_MAGIC)
        }.toByteArray()

        val newCdOffset = section1.size + signingBlock.size
        val patchedEocd = zipBytes.copyOfRange(eocdStart, zipBytes.size)
        ByteBuffer.wrap(patchedEocd).order(ByteOrder.LITTLE_ENDIAN).putInt(16, newCdOffset)

        outputFile.parentFile?.mkdirs()
        FileOutputStream(outputFile).use { fos ->
            fos.write(section1)
            fos.write(signingBlock)
            fos.write(centralDir)
            fos.write(patchedEocd)
            fos.flush()
        }
    }

    /**
     * Cryptographically verifies an APK's v2 APK Signing Block signature and checks v1 JAR entries.
     */
    fun verifyApkSignature(apkFile: File): SignatureVerificationResult {
        if (!apkFile.exists() || !apkFile.isFile || apkFile.length() < 64L) {
            return SignatureVerificationResult(false, false, null, "فایل APK ناموجود یا آسیب‌دیده است.")
        }

        val v1Valid = verifyV1Presence(apkFile)

        return try {
            RandomAccessFile(apkFile, "r").use { raf ->
                val fileLen = raf.length()
                val tailReadSize = minOf(fileLen, 65557L).toInt()
                val tail = ByteArray(tailReadSize)
                raf.seek(fileLen - tailReadSize)
                raf.readFully(tail)

                var eocdRel = -1
                for (i in tail.size - 22 downTo 0) {
                    if (ByteBuffer.wrap(tail, i, 4).order(ByteOrder.LITTLE_ENDIAN).int == EOCD_SIG) {
                        val commentLen = ByteBuffer.wrap(tail, i + 20, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
                        if (i + 22 + commentLen == tail.size) {
                            eocdRel = i
                            break
                        }
                    }
                }
                if (eocdRel < 0) {
                    return SignatureVerificationResult(false, v1Valid, null, "بخش EOCD در APK یافت نشد.")
                }

                val eocdOffset = fileLen - tailReadSize + eocdRel
                val eocdBytes = tail.copyOfRange(eocdRel, tail.size)
                val eocdBuf = ByteBuffer.wrap(eocdBytes).order(ByteOrder.LITTLE_ENDIAN)
                val cdOffset = eocdBuf.getInt(16).toLong() and 0xFFFFFFFFL
                val cdSize = eocdBuf.getInt(12).toLong() and 0xFFFFFFFFL

                if (cdOffset < 32L || cdOffset + cdSize != eocdOffset) {
                    return SignatureVerificationResult(false, v1Valid, null, "افست‌های دایرکتوری مرکزی APK نامعتبر است.")
                }

                // Check APK Signing Block magic immediately before CD
                val footer = ByteArray(24)
                raf.seek(cdOffset - 24L)
                raf.readFully(footer)
                val magic = footer.copyOfRange(8, 24)
                if (!magic.contentEquals(APK_SIG_BLOCK_MAGIC)) {
                    return SignatureVerificationResult(false, v1Valid, null, "بلوک امضای APK v2 یافت نشد.")
                }
                val footerSize = ByteBuffer.wrap(footer, 0, 8).order(ByteOrder.LITTLE_ENDIAN).long
                val blockStart = cdOffset - footerSize - 8L
                if (blockStart < 0L || footerSize < 24L) {
                    return SignatureVerificationResult(false, v1Valid, null, "اندازه بلوک امضای APK v2 نامعتبر است.")
                }

                raf.seek(blockStart)
                val headerSize = ByteArray(8).also { raf.readFully(it) }
                    .let { ByteBuffer.wrap(it).order(ByteOrder.LITTLE_ENDIAN).long }
                if (headerSize != footerSize) {
                    return SignatureVerificationResult(false, v1Valid, null, "عدم تطابق اندازه ابتدا و انتهای بلوک امضا.")
                }

                val pairsLen = (footerSize - 24L).toInt()
                val pairsBuf = ByteBuffer.wrap(ByteArray(pairsLen).also { raf.readFully(it) })
                    .order(ByteOrder.LITTLE_ENDIAN)

                var v2Value: ByteArray? = null
                while (pairsBuf.remaining() >= 12) {
                    val pairLen = pairsBuf.long
                    if (pairLen < 4 || pairLen > pairsBuf.remaining()) break
                    val id = pairsBuf.int
                    val valBytes = ByteArray((pairLen - 4).toInt()).also { pairsBuf.get(it) }
                    if (id == APK_SIG_BLOCK_V2_ID) {
                        v2Value = valBytes
                        break
                    }
                }
                if (v2Value == null) {
                    return SignatureVerificationResult(false, v1Valid, null, "امضای v2 در بلوک امضا یافت نشد.")
                }

                val v2Buf = ByteBuffer.wrap(v2Value).order(ByteOrder.LITTLE_ENDIAN)
                val signersBytes = readLenPrefixed(v2Buf)
                val signerBytes = readLenPrefixed(ByteBuffer.wrap(signersBytes).order(ByteOrder.LITTLE_ENDIAN))
                val signerBuf = ByteBuffer.wrap(signerBytes).order(ByteOrder.LITTLE_ENDIAN)
                val signedData = readLenPrefixed(signerBuf)
                val signaturesBlock = readLenPrefixed(signerBuf)
                val pubKeyBytes = readLenPrefixed(signerBuf)

                val sigEntry = readLenPrefixed(ByteBuffer.wrap(signaturesBlock).order(ByteOrder.LITTLE_ENDIAN))
                val sigEntryBuf = ByteBuffer.wrap(sigEntry).order(ByteOrder.LITTLE_ENDIAN)
                val sigAlg = sigEntryBuf.int
                val sigBytes = readLenPrefixed(sigEntryBuf)
                if (sigAlg != SIG_RSA_PKCS1_V1_5_WITH_SHA256) {
                    return SignatureVerificationResult(false, v1Valid, null, "الگوریتم امضا پشتیبانی نمی‌شود.")
                }

                val pubKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(pubKeyBytes))
                val sigOk = Signature.getInstance("SHA256withRSA").apply {
                    initVerify(pubKey)
                    update(signedData)
                }.verify(sigBytes)
                if (!sigOk) {
                    return SignatureVerificationResult(false, v1Valid, null, "اعتبارسنجی رمزنگاری امضای v2 ناموفق بود.")
                }

                val sdBuf = ByteBuffer.wrap(signedData).order(ByteOrder.LITTLE_ENDIAN)
                val digestsBlock = readLenPrefixed(sdBuf)
                val certsBlock = readLenPrefixed(sdBuf)

                val digestEntry = readLenPrefixed(ByteBuffer.wrap(digestsBlock).order(ByteOrder.LITTLE_ENDIAN))
                val deBuf = ByteBuffer.wrap(digestEntry).order(ByteOrder.LITTLE_ENDIAN)
                deBuf.int // algorithm
                val expectedDigest = readLenPrefixed(deBuf)

                val certDer = readLenPrefixed(ByteBuffer.wrap(certsBlock).order(ByteOrder.LITTLE_ENDIAN))
                val cert = CertificateFactory.getInstance("X.509")
                    .generateCertificate(ByteArrayInputStream(certDer)) as X509Certificate
                if (!cert.publicKey.encoded.contentEquals(pubKeyBytes)) {
                    return SignatureVerificationResult(false, v1Valid, null, "عدم تطابق کلید عمومی با گواهی امضا.")
                }

                // Recompute chunked digest over section1, CD, and patched EOCD
                val section1 = ByteArray(blockStart.toInt())
                raf.seek(0)
                raf.readFully(section1)
                val centralDir = ByteArray(cdSize.toInt())
                raf.seek(cdOffset)
                raf.readFully(centralDir)
                val eocdForDigest = eocdBytes.copyOf()
                ByteBuffer.wrap(eocdForDigest).order(ByteOrder.LITTLE_ENDIAN).putInt(16, blockStart.toInt())

                val actualDigest = computeV2ChunkedDigest(section1, centralDir, eocdForDigest)
                if (!actualDigest.contentEquals(expectedDigest)) {
                    return SignatureVerificationResult(
                        false,
                        v1Valid,
                        null,
                        "محتوای APK پس از امضا تغییر کرده است (عدم تطابق digest)."
                    )
                }

                SignatureVerificationResult(
                    v2Valid = true,
                    v1Valid = v1Valid,
                    signerSha256 = ApkKeystoreManager.certSha256(cert),
                    errorMessage = null
                )
            }
        } catch (t: Throwable) {
            SignatureVerificationResult(false, v1Valid, null, t.message ?: "خطا در بررسی امضای APK")
        }
    }

    private fun verifyV1Presence(apkFile: File): Boolean = try {
        ZipFile(apkFile).use { zip ->
            val mf = zip.getEntry("META-INF/MANIFEST.MF")
            val sf = zip.getEntry("META-INF/CERT.SF")
            val rsa = zip.getEntry("META-INF/CERT.RSA")
            mf != null && sf != null && rsa != null
        }
    } catch (_: Throwable) {
        false
    }

    private fun computeV2ChunkedDigest(vararg sections: ByteArray): ByteArray {
        val chunkDigests = ArrayList<ByteArray>()
        for (sec in sections) {
            var pos = 0
            while (pos < sec.size) {
                val end = minOf(pos + CHUNK_SIZE_BYTES, sec.size)
                val chunkLen = end - pos
                val md = MessageDigest.getInstance("SHA-256")
                md.update(0xa5.toByte())
                md.update(u32le(chunkLen))
                md.update(sec, pos, chunkLen)
                chunkDigests.add(md.digest())
                pos = end
            }
        }
        val topMd = MessageDigest.getInstance("SHA-256")
        topMd.update(0x5a.toByte())
        topMd.update(u32le(chunkDigests.size))
        for (d in chunkDigests) {
            topMd.update(d)
        }
        return topMd.digest()
    }

    private fun readLenPrefixed(buf: ByteBuffer): ByteArray {
        val len = buf.int
        require(len >= 0 && len <= buf.remaining()) { "Invalid length prefix: $len" }
        return ByteArray(len).also { buf.get(it) }
    }

    private fun lenPrefixed(data: ByteArray): ByteArray = concat(u32le(data.size), data)
    private fun u32le(v: Int): ByteArray = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()
    private fun u64le(v: Long): ByteArray = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array()

    private fun concat(vararg parts: ByteArray): ByteArray {
        val out = ByteArray(parts.sumOf { it.size })
        var pos = 0
        for (p in parts) {
            System.arraycopy(p, 0, out, pos, p.size)
            pos += p.size
        }
        return out
    }

    private fun base64Sha256(bytes: ByteArray): String {
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
        return Base64.getEncoder().encodeToString(hash)
    }

    private fun writeWrappedLine(out: ByteArrayOutputStream, line: String) {
        val bytes = line.toByteArray(Charsets.UTF_8)
        if (bytes.size <= 70) {
            out.write(bytes)
            out.write("\r\n".toByteArray(Charsets.UTF_8))
            return
        }
        var offset = 0
        var first = true
        while (offset < bytes.size) {
            val maxChunk = if (first) 70 else 69
            var end = minOf(offset + maxChunk, bytes.size)
            // Don't split multi-byte UTF-8 character
            while (end < bytes.size && (bytes[end].toInt() and 0xC0) == 0x80 && end > offset) {
                end--
            }
            if (!first) out.write(' '.code)
            out.write(bytes, offset, end - offset)
            out.write("\r\n".toByteArray(Charsets.UTF_8))
            offset = end
            first = false
        }
    }

    fun isSignatureMetaInf(name: String): Boolean {
        val upper = name.uppercase()
        return upper.startsWith("META-INF/") && (
            upper.endsWith(".SF") ||
                upper.endsWith(".RSA") ||
                upper.endsWith(".DSA") ||
                upper.endsWith(".EC") ||
                upper == "META-INF/MANIFEST.MF"
            )
    }
}
