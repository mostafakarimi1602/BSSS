package com.example.apk

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Spec-compliant Android Binary XML (AXML) patcher and reader.
 * Supports both UTF-8 and UTF-16LE string pools and patches:
 * - manifest/@package
 * - manifest/@android:versionCode
 * - manifest/@android:versionName
 * - application/@android:label (literal string)
 * - activity/@android:label (literal string)
 * - optional provider/@android:authorities prefix
 */
object AxmlPatcher {
    private const val RES_XML_TYPE = 0x0003
    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val RES_XML_START_ELEMENT_TYPE = 0x0102
    private const val UTF8_FLAG = 1 shl 8

    private const val TYPE_STRING = 0x03
    private const val TYPE_INT_DEC = 0x10
    private const val TYPE_INT_BOOLEAN = 0x12
    private const val NO_INDEX = -1

    data class PatchRequest(
        val packageName: String,
        val versionCode: Int,
        val versionName: String,
        val appLabel: String
    )

    fun patch(axmlBytes: ByteArray, request: PatchRequest): ByteArray {
        val buf = ByteBuffer.wrap(axmlBytes).order(ByteOrder.LITTLE_ENDIAN)
        require(axmlBytes.size >= 8) { "Invalid AXML: too short" }
        val fileType = buf.getShort(0).toInt() and 0xFFFF
        require(fileType == RES_XML_TYPE) { "Invalid AXML header type: 0x${fileType.toString(16)}" }
        val xmlHeaderSize = buf.getShort(2).toInt() and 0xFFFF

        // Locate string pool chunk right after XML header
        val spOffset = xmlHeaderSize
        val spType = buf.getShort(spOffset).toInt() and 0xFFFF
        require(spType == RES_STRING_POOL_TYPE) { "Expected string pool chunk at offset $spOffset" }
        val spSize = buf.getInt(spOffset + 4)
        val parsedPool = parseStringPool(axmlBytes, spOffset)

        // Append new strings preserving every existing index so resource maps and untouched refs stay valid
        val strings = parsedPool.strings.toMutableList()
        fun appendString(value: String): Int {
            val idx = strings.size
            strings.add(value)
            return idx
        }

        val newPkgIdx = appendString(request.packageName)
        val newVerNameIdx = appendString(request.versionName)
        val newAppLabelIdx = appendString(request.appLabel)

        // Copy tail chunks (resource map + XML nodes) to mutate attribute entries in place
        val tailStart = spOffset + spSize
        val tailBytes = axmlBytes.copyOfRange(tailStart, axmlBytes.size)
        val tailBuf = ByteBuffer.wrap(tailBytes).order(ByteOrder.LITTLE_ENDIAN)

        var oldPackageName: String? = null
        var offset = 0
        while (offset + 8 <= tailBytes.size) {
            val chunkType = tailBuf.getShort(offset).toInt() and 0xFFFF
            val chunkHeaderSize = tailBuf.getShort(offset + 2).toInt() and 0xFFFF
            val chunkSize = tailBuf.getInt(offset + 4)
            if (chunkSize < 8 || offset + chunkSize > tailBytes.size) break

            if (chunkType == RES_XML_START_ELEMENT_TYPE && chunkHeaderSize >= 16) {
                val extOffset = offset + chunkHeaderSize
                val nameIdx = tailBuf.getInt(extOffset + 4)
                val attrStart = tailBuf.getShort(extOffset + 8).toInt() and 0xFFFF
                val attrSize = tailBuf.getShort(extOffset + 10).toInt() and 0xFFFF
                val attrCount = tailBuf.getShort(extOffset + 12).toInt() and 0xFFFF
                val tagName = strings.getOrNull(nameIdx)

                for (i in 0 until attrCount) {
                    val attrOffset = extOffset + attrStart + i * attrSize
                    if (attrOffset + 20 > tailBytes.size) break
                    val attrNameIdx = tailBuf.getInt(attrOffset + 4)
                    val attrName = strings.getOrNull(attrNameIdx) ?: continue
                    val valueType = (tailBuf.get(attrOffset + 15).toInt() and 0xFF)

                    when {
                        tagName == "manifest" && attrName == "package" -> {
                            val prevIdx = tailBuf.getInt(attrOffset + 8)
                            if (prevIdx >= 0) oldPackageName = strings.getOrNull(prevIdx)
                            tailBuf.putInt(attrOffset + 8, newPkgIdx)
                            tailBuf.put(attrOffset + 15, TYPE_STRING.toByte())
                            tailBuf.putInt(attrOffset + 16, newPkgIdx)
                        }
                        tagName == "manifest" && attrName == "versionCode" -> {
                            tailBuf.putInt(attrOffset + 8, NO_INDEX)
                            tailBuf.put(attrOffset + 15, TYPE_INT_DEC.toByte())
                            tailBuf.putInt(attrOffset + 16, request.versionCode)
                        }
                        tagName == "manifest" && attrName == "versionName" -> {
                            tailBuf.putInt(attrOffset + 8, newVerNameIdx)
                            tailBuf.put(attrOffset + 15, TYPE_STRING.toByte())
                            tailBuf.putInt(attrOffset + 16, newVerNameIdx)
                        }
                        (tagName == "application" || tagName == "activity") && attrName == "label" -> {
                            tailBuf.putInt(attrOffset + 8, newAppLabelIdx)
                            tailBuf.put(attrOffset + 15, TYPE_STRING.toByte())
                            tailBuf.putInt(attrOffset + 16, newAppLabelIdx)
                        }
                        tagName == "application" && attrName == "debuggable" && valueType == TYPE_INT_BOOLEAN -> {
                            tailBuf.putInt(attrOffset + 16, 0)
                        }
                        tagName == "provider" && attrName == "authorities" && oldPackageName != null -> {
                            val rawIdx = tailBuf.getInt(attrOffset + 8)
                            val oldAuth = strings.getOrNull(rawIdx)
                            if (oldAuth != null && oldAuth.startsWith(oldPackageName)) {
                                val updated = request.packageName + oldAuth.removePrefix(oldPackageName)
                                val newAuthIdx = appendString(updated)
                                tailBuf.putInt(attrOffset + 8, newAuthIdx)
                                tailBuf.put(attrOffset + 15, TYPE_STRING.toByte())
                                tailBuf.putInt(attrOffset + 16, newAuthIdx)
                            }
                        }
                    }
                }
            }
            offset += chunkSize
        }

        val encodedPool = encodeStringPool(
            strings = strings,
            isUtf8 = parsedPool.isUtf8,
            styleOffsets = parsedPool.styleOffsets,
            styleBytes = parsedPool.styleBytes
        )
        val totalSize = xmlHeaderSize + encodedPool.size + tailBytes.size
        val out = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN)
        out.put(axmlBytes, 0, xmlHeaderSize)
        out.putInt(4, totalSize)
        out.put(encodedPool)
        out.put(tailBytes)
        return out.array()
    }

    fun parseManifest(axmlBytes: ByteArray): ParsedManifestInfo {
        val buf = ByteBuffer.wrap(axmlBytes).order(ByteOrder.LITTLE_ENDIAN)
        require(axmlBytes.size >= 8) { "Invalid AXML: too short" }
        val fileType = buf.getShort(0).toInt() and 0xFFFF
        require(fileType == RES_XML_TYPE) { "Invalid AXML header type" }
        val xmlHeaderSize = buf.getShort(2).toInt() and 0xFFFF
        val spOffset = xmlHeaderSize
        val spSize = buf.getInt(spOffset + 4)
        val pool = parseStringPool(axmlBytes, spOffset)
        val strings = pool.strings

        var packageName: String? = null
        var versionCode: Int? = null
        var versionName: String? = null
        var appLabel: String? = null
        var isDebuggable = false
        var insideActivity = false
        var hasMain = false
        var hasLauncher = false
        var hasLauncherActivity = false

        var offset = spOffset + spSize
        while (offset + 8 <= axmlBytes.size) {
            val chunkType = buf.getShort(offset).toInt() and 0xFFFF
            val chunkHeaderSize = buf.getShort(offset + 2).toInt() and 0xFFFF
            val chunkSize = buf.getInt(offset + 4)
            if (chunkSize < 8 || offset + chunkSize > axmlBytes.size) break

            if (chunkType == RES_XML_START_ELEMENT_TYPE && chunkHeaderSize >= 16) {
                val extOffset = offset + chunkHeaderSize
                val tagName = strings.getOrNull(buf.getInt(extOffset + 4))
                val attrStart = buf.getShort(extOffset + 8).toInt() and 0xFFFF
                val attrSize = buf.getShort(extOffset + 10).toInt() and 0xFFFF
                val attrCount = buf.getShort(extOffset + 12).toInt() and 0xFFFF

                if (tagName == "activity") {
                    insideActivity = true
                }
                for (i in 0 until attrCount) {
                    val ao = extOffset + attrStart + i * attrSize
                    if (ao + 20 > axmlBytes.size) break
                    val attrName = strings.getOrNull(buf.getInt(ao + 4)) ?: continue
                    val rawIdx = buf.getInt(ao + 8)
                    val vType = buf.get(ao + 15).toInt() and 0xFF
                    val vData = buf.getInt(ao + 16)
                    val strVal = if (rawIdx >= 0) strings.getOrNull(rawIdx)
                        else if (vType == TYPE_STRING && vData >= 0) strings.getOrNull(vData)
                        else null

                    when {
                        tagName == "manifest" && attrName == "package" -> packageName = strVal
                        tagName == "manifest" && attrName == "versionCode" -> versionCode = vData
                        tagName == "manifest" && attrName == "versionName" -> versionName = strVal
                        tagName == "application" && attrName == "label" -> appLabel = strVal
                        tagName == "application" && attrName == "debuggable" -> isDebuggable = vData != 0
                        insideActivity && tagName == "action" && attrName == "name" &&
                            strVal == "android.intent.action.MAIN" -> hasMain = true
                        insideActivity && tagName == "category" && attrName == "name" &&
                            strVal == "android.intent.category.LAUNCHER" -> hasLauncher = true
                    }
                }
                if (hasMain && hasLauncher) hasLauncherActivity = true
            } else if (chunkType == 0x0103 && chunkHeaderSize >= 16) {
                val extOffset = offset + chunkHeaderSize
                val tagName = strings.getOrNull(buf.getInt(extOffset + 4))
                if (tagName == "activity") {
                    insideActivity = false
                    hasMain = false
                    hasLauncher = false
                }
            }
            offset += chunkSize
        }

        return ParsedManifestInfo(
            packageName = packageName,
            versionCode = versionCode,
            versionName = versionName,
            appLabel = appLabel,
            hasLauncherActivity = hasLauncherActivity,
            isDebuggable = isDebuggable
        )
    }

    private data class StringPoolData(
        val strings: List<String>,
        val isUtf8: Boolean,
        val styleOffsets: IntArray,
        val styleBytes: ByteArray
    )

    private fun parseStringPool(bytes: ByteArray, offset: Int): StringPoolData {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val headerSize = buf.getShort(offset + 2).toInt() and 0xFFFF
        val chunkSize = buf.getInt(offset + 4)
        val stringCount = buf.getInt(offset + 8)
        val styleCount = buf.getInt(offset + 12)
        val flags = buf.getInt(offset + 16)
        val stringsStart = buf.getInt(offset + 20)
        val stylesStart = buf.getInt(offset + 24)
        val isUtf8 = (flags and UTF8_FLAG) != 0

        val stringOffsets = IntArray(stringCount) { i ->
            buf.getInt(offset + headerSize + i * 4)
        }
        val styleOffsets = IntArray(styleCount) { i ->
            buf.getInt(offset + headerSize + stringCount * 4 + i * 4)
        }

        val dataBase = offset + stringsStart
        val strings = ArrayList<String>(stringCount)
        for (rel in stringOffsets) {
            var pos = dataBase + rel
            if (isUtf8) {
                // Skip UTF-16 char length
                val first1 = bytes[pos++].toInt() and 0xFF
                if ((first1 and 0x80) != 0) pos++
                // Read UTF-8 byte length
                var byteLen = bytes[pos++].toInt() and 0xFF
                if ((byteLen and 0x80) != 0) {
                    val low = bytes[pos++].toInt() and 0xFF
                    byteLen = ((byteLen and 0x7F) shl 8) or low
                }
                strings.add(String(bytes, pos, byteLen, Charsets.UTF_8))
            } else {
                var charLen = buf.getShort(pos).toInt() and 0xFFFF
                pos += 2
                if ((charLen and 0x8000) != 0) {
                    val low = buf.getShort(pos).toInt() and 0xFFFF
                    pos += 2
                    charLen = ((charLen and 0x7FFF) shl 16) or low
                }
                val byteLen = charLen * 2
                strings.add(String(bytes, pos, byteLen, Charsets.UTF_16LE))
            }
        }

        val styleBytes = if (styleCount > 0 && stylesStart > 0 && offset + stylesStart < offset + chunkSize) {
            bytes.copyOfRange(offset + stylesStart, offset + chunkSize)
        } else {
            ByteArray(0)
        }

        return StringPoolData(strings, isUtf8, styleOffsets, styleBytes)
    }

    private fun encodeStringPool(
        strings: List<String>,
        isUtf8: Boolean,
        styleOffsets: IntArray,
        styleBytes: ByteArray
    ): ByteArray {
        val stringData = ByteArrayOutputStream()
        val offsets = IntArray(strings.size)

        for (i in strings.indices) {
            offsets[i] = stringData.size()
            val s = strings[i]
            if (isUtf8) {
                val utf16Len = s.length
                val utf8 = s.toByteArray(Charsets.UTF_8)
                writeUtf8Len(stringData, utf16Len)
                writeUtf8Len(stringData, utf8.size)
                stringData.write(utf8)
                stringData.write(0)
            } else {
                val utf16Len = s.length
                writeUtf16Len(stringData, utf16Len)
                stringData.write(s.toByteArray(Charsets.UTF_16LE))
                stringData.write(0)
                stringData.write(0)
            }
        }

        // Pad string data to 4-byte alignment
        while (stringData.size() % 4 != 0) {
            stringData.write(0)
        }

        val stringBytes = stringData.toByteArray()
        val headerSize = 28
        val offsetsTableSize = strings.size * 4 + styleOffsets.size * 4
        val stringsStart = headerSize + offsetsTableSize
        val stylesStart = if (styleOffsets.isNotEmpty() && styleBytes.isNotEmpty()) {
            stringsStart + stringBytes.size
        } else 0
        val chunkSize = stringsStart + stringBytes.size + styleBytes.size
        val flags = if (isUtf8) UTF8_FLAG else 0

        val out = ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN)
        out.putShort(RES_STRING_POOL_TYPE.toShort())
        out.putShort(headerSize.toShort())
        out.putInt(chunkSize)
        out.putInt(strings.size)
        out.putInt(styleOffsets.size)
        out.putInt(flags)
        out.putInt(stringsStart)
        out.putInt(stylesStart)
        for (o in offsets) out.putInt(o)
        for (so in styleOffsets) out.putInt(so)
        out.put(stringBytes)
        if (styleBytes.isNotEmpty()) out.put(styleBytes)
        return out.array()
    }

    private fun writeUtf8Len(out: ByteArrayOutputStream, len: Int) {
        if (len >= 0x80) {
            out.write(((len shr 8) and 0x7F) or 0x80)
            out.write(len and 0xFF)
        } else {
            out.write(len and 0x7F)
        }
    }

    private fun writeUtf16Len(out: ByteArrayOutputStream, len: Int) {
        if (len >= 0x8000) {
            out.write(len and 0xFF)
            out.write(((len shr 8) and 0x7F) or 0x80)
            out.write(len and 0xFF)
            out.write((len shr 8) and 0xFF)
        } else {
            out.write(len and 0xFF)
            out.write((len shr 8) and 0xFF)
        }
    }
}
