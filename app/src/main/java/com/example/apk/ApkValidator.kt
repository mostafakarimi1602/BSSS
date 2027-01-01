package com.example.apk

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Validates a generated APK on-device before final publication:
 * existence, ZIP integrity, binary AndroidManifest.xml metadata match,
 * classes.dex, STORED + 4-byte-aligned resources.arsc, launcher icons,
 * project JSON, all referenced media assets, and cryptographic v2 + v1 signature.
 */
object ApkValidator {
    private val REQUIRED_ICON_ENTRIES = listOf(
        "res/mipmap-mdpi-v4/ic_launcher.png",
        "res/mipmap-hdpi-v4/ic_launcher.png",
        "res/mipmap-xhdpi-v4/ic_launcher.png",
        "res/mipmap-xxhdpi-v4/ic_launcher.png",
        "res/mipmap-xxxhdpi-v4/ic_launcher.png"
    )
    private val ALT_ICON_ENTRIES = listOf(
        "res/mipmap-mdpi/ic_launcher.png",
        "res/mipmap-hdpi/ic_launcher.png",
        "res/mipmap-xhdpi/ic_launcher.png",
        "res/mipmap-xxhdpi/ic_launcher.png",
        "res/mipmap-xxxhdpi/ic_launcher.png"
    )

    fun validate(
        apkFile: File,
        expectedConfig: BuildConfigSpec,
        expectedMediaAssets: List<String>,
        requireSignature: Boolean = true
    ): ApkValidationReport {
        val errors = mutableListOf<String>()
        if (!apkFile.exists() || !apkFile.isFile || apkFile.length() <= 0L) {
            return ApkValidationReport(
                isValid = false,
                fileExists = false,
                validZip = false,
                manifestInfo = null,
                manifestMatches = false,
                hasClassesDex = false,
                hasResourcesArsc = false,
                resourcesArscAlignedAndStored = false,
                hasLauncherIcons = false,
                hasProjectJson = false,
                allMediaAssetsPresent = false,
                signatureResult = SignatureVerificationResult(false, false, null, "فایل APK موجود نیست."),
                errors = listOf("فایل خروجی APK ایجاد نشده یا خالی است.")
            )
        }

        var validZip = false
        var manifestInfo: ParsedManifestInfo? = null
        var manifestMatches = false
        var hasClassesDex = false
        var hasResourcesArsc = false
        var hasLauncherIcons = false
        var hasProjectJson = false
        var allMediaPresent = true

        try {
            ZipFile(apkFile).use { zip ->
                validZip = true
                val manifestEntry = zip.getEntry("AndroidManifest.xml")
                if (manifestEntry == null) {
                    errors.add("فایل AndroidManifest.xml در APK یافت نشد.")
                } else {
                    val manifestBytes = zip.getInputStream(manifestEntry).use { it.readBytes() }
                    manifestInfo = AxmlPatcher.parseManifest(manifestBytes)
                    val pkgOk = manifestInfo.packageName == expectedConfig.packageName.trim()
                    val verCodeOk = manifestInfo.versionCode == expectedConfig.versionCode
                    val verNameOk = manifestInfo.versionName == expectedConfig.versionName.trim()
                    val labelOk = manifestInfo.appLabel == expectedConfig.appName.trim()
                    val launcherOk = manifestInfo.hasLauncherActivity
                    manifestMatches = pkgOk && verCodeOk && verNameOk && labelOk && launcherOk
                    if (!pkgOk) errors.add("شناسه بسته داخل Manifest (${manifestInfo.packageName}) با مقدار انتظار (${expectedConfig.packageName}) تطابق ندارد.")
                    if (!verCodeOk) errors.add("کد نسخه داخل Manifest (${manifestInfo.versionCode}) تطابق ندارد.")
                    if (!verNameOk) errors.add("نام نسخه داخل Manifest (${manifestInfo.versionName}) تطابق ندارد.")
                    if (!labelOk) errors.add("نام نمایشی داخل Manifest (${manifestInfo.appLabel}) تطابق ندارد.")
                    if (!launcherOk) errors.add("فعالیت راه‌انداز اصلی (MAIN/LAUNCHER) در Manifest یافت نشد.")
                }

                hasClassesDex = zip.getEntry("classes.dex") != null
                if (!hasClassesDex) errors.add("فایل اجرایی classes.dex در APK موجود نیست.")

                val arscEntry = zip.getEntry("resources.arsc")
                hasResourcesArsc = arscEntry != null
                if (!hasResourcesArsc) errors.add("فایل resources.arsc در APK موجود نیست.")

                val hasV4Icons = REQUIRED_ICON_ENTRIES.any { zip.getEntry(it) != null }
                val hasPlainIcons = ALT_ICON_ENTRIES.any { zip.getEntry(it) != null }
                val hasAnyResPngIcon = zip.entries().toList().any { e ->
                    if (!e.name.startsWith("res/") || !e.name.endsWith(".png")) return@any false
                    val head = ByteArray(8)
                    val read = zip.getInputStream(e).use { it.read(head) }
                    read == 8 &&
                        head[0] == 0x89.toByte() &&
                        head[1] == 0x50.toByte() &&
                        head[2] == 0x4E.toByte() &&
                        head[3] == 0x47.toByte()
                }
                hasLauncherIcons = hasV4Icons || hasPlainIcons || hasAnyResPngIcon
                if (!hasLauncherIcons) errors.add("تصاویر آیکن برنامه (ic_launcher.png) در APK یافت نشد.")

                val jsonEntry = zip.getEntry(RuntimeProjectSerializer.RUNTIME_JSON_ASSET_PATH)
                hasProjectJson = jsonEntry != null && zip.getInputStream(jsonEntry).use {
                    it.readBytes().isNotEmpty()
                }
                if (!hasProjectJson) errors.add("فایل اطلاعات پروژه (barnamehsaz_project.json) در APK موجود نیست.")

                for (assetRel in expectedMediaAssets) {
                    val entryName = "assets/$assetRel"
                    val entry: ZipEntry? = zip.getEntry(entryName)
                    if (entry == null || entry.size <= 0L) {
                        allMediaPresent = false
                        errors.add("فایل رسانه بسته‌بندی‌شده یافت نشد: $assetRel")
                    }
                }
            }
        } catch (t: Throwable) {
            errors.add("فایل APK یک آرشیو ZIP معتبر نیست: ${t.message ?: "خطای نامشخص"}")
        }

        val arscAligned = if (validZip && hasResourcesArsc) {
            checkEntryStoredAndAligned(apkFile, "resources.arsc", 4).also { ok ->
                if (!ok) errors.add("فایل resources.arsc به‌صورت فشرده‌نشده و هم‌تراز ۴ بایتی ذخیره نشده است.")
            }
        } else false

        val sigResult = if (requireSignature) {
            ApkSigner.verifyApkSignature(apkFile).also { res ->
                if (!res.isValid) {
                    errors.add(res.errorMessage ?: "امضای دیجیتال APK نامعتبر است.")
                }
            }
        } else {
            SignatureVerificationResult(true, true, null, null)
        }

        val isValid = validZip &&
            manifestMatches &&
            hasClassesDex &&
            hasResourcesArsc &&
            arscAligned &&
            hasLauncherIcons &&
            hasProjectJson &&
            allMediaPresent &&
            (!requireSignature || sigResult.isValid)

        return ApkValidationReport(
            isValid = isValid,
            fileExists = true,
            validZip = validZip,
            manifestInfo = manifestInfo,
            manifestMatches = manifestMatches,
            hasClassesDex = hasClassesDex,
            hasResourcesArsc = hasResourcesArsc,
            resourcesArscAlignedAndStored = arscAligned,
            hasLauncherIcons = hasLauncherIcons,
            hasProjectJson = hasProjectJson,
            allMediaAssetsPresent = allMediaPresent,
            signatureResult = sigResult,
            errors = errors
        )
    }

    /**
     * Reads ZIP local file headers directly to verify STORED compression and data offset alignment.
     */
    fun checkEntryStoredAndAligned(apkFile: File, targetEntryName: String, align: Int): Boolean {
        return try {
            RandomAccessFile(apkFile, "r").use { raf ->
                val targetBytes = targetEntryName.toByteArray(Charsets.UTF_8)
                val fileLen = raf.length()
                val tailRead = minOf(fileLen, 65557L).toInt()
                val tail = ByteArray(tailRead)
                raf.seek(fileLen - tailRead)
                raf.readFully(tail)
                var eocdRel = -1
                for (i in tail.size - 22 downTo 0) {
                    if (ByteBuffer.wrap(tail, i, 4).order(ByteOrder.LITTLE_ENDIAN).int == 0x06054b50) {
                        val commentLen = ByteBuffer.wrap(tail, i + 20, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
                        if (i + 22 + commentLen == tail.size) {
                            eocdRel = i
                            break
                        }
                    }
                }
                if (eocdRel < 0) return false
                val eocdBuf = ByteBuffer.wrap(tail.copyOfRange(eocdRel, eocdRel + 22)).order(ByteOrder.LITTLE_ENDIAN)
                val cdOffset = eocdBuf.getInt(16).toLong() and 0xFFFFFFFFL
                val totalEntries = eocdBuf.getShort(10).toInt() and 0xFFFF

                raf.seek(cdOffset)
                for (i in 0 until totalEntries) {
                    val cdh = ByteArray(46).also { raf.readFully(it) }
                    val buf = ByteBuffer.wrap(cdh).order(ByteOrder.LITTLE_ENDIAN)
                    if (buf.int != 0x02014b50) return false
                    val method = buf.getShort(10).toInt() and 0xFFFF
                    val nameLen = buf.getShort(28).toInt() and 0xFFFF
                    val extraLen = buf.getShort(30).toInt() and 0xFFFF
                    val commentLen = buf.getShort(32).toInt() and 0xFFFF
                    val localOffset = buf.getInt(42).toLong() and 0xFFFFFFFFL
                    val nameBytes = ByteArray(nameLen).also { raf.readFully(it) }
                    if (extraLen > 0) raf.skipBytes(extraLen)
                    if (commentLen > 0) raf.skipBytes(commentLen)

                    if (nameBytes.contentEquals(targetBytes)) {
                        if (method != 0) return false
                        val lfh = ByteArray(30)
                        raf.seek(localOffset)
                        raf.readFully(lfh)
                        val lBuf = ByteBuffer.wrap(lfh).order(ByteOrder.LITTLE_ENDIAN)
                        val lNameLen = lBuf.getShort(26).toInt() and 0xFFFF
                        val lExtraLen = lBuf.getShort(28).toInt() and 0xFFFF
                        val dataOffset = localOffset + 30L + lNameLen + lExtraLen
                        return (dataOffset % align.toLong()) == 0L
                    }
                }
                false
            }
        } catch (_: Throwable) {
            false
        }
    }
}
