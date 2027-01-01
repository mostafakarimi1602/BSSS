package com.example.apk

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32
import java.util.zip.Deflater

data class ApkEntryInput(
    val name: String,
    val bytes: ByteArray,
    val stored: Boolean = false,
    val alignBytes: Int = 4
)

data class WrittenApkArchive(
    val centralDirectoryOffset: Long,
    val centralDirectorySize: Long,
    val eocdOffset: Long,
    val totalSize: Long
)

/**
 * Pure-Kotlin APK ZIP writer with exact 4-byte alignment for STORED entries
 * (required for resources.arsc on Android 11+ and direct AssetFileDescriptor media playback).
 */
object ApkZipAlignWriter {
    private const val LOCAL_HEADER_SIG = 0x04034b50
    private const val CENTRAL_DIR_SIG = 0x02014b50
    private const val EOCD_SIG = 0x06054b50
    private const val FLAG_UTF8 = 0x0800
    private const val METHOD_STORED = 0
    private const val METHOD_DEFLATED = 8
    private const val VERSION_MADE_BY = 20
    private const val VERSION_NEEDED = 20
    // Deterministic DOS timestamp (2024-01-01 00:00:00) for reproducible output
    private const val DOS_TIME = 0
    private const val DOS_DATE = ((2024 - 1980) shl 9) or (1 shl 5) or 1

    private data class WrittenEntryMeta(
        val nameBytes: ByteArray,
        val isUtf8: Boolean,
        val method: Int,
        val crc: Long,
        val compressedSize: Int,
        val uncompressedSize: Int,
        val localHeaderOffset: Int
    )

    fun write(entries: List<ApkEntryInput>, out: OutputStream): WrittenApkArchive {
        val metas = ArrayList<WrittenEntryMeta>(entries.size)
        var offset = 0L

        for (entry in entries) {
            val nameBytes = entry.name.toByteArray(Charsets.UTF_8)
            val isUtf8 = entry.name.any { it.code > 0x7F }
            val crc32 = CRC32().apply { update(entry.bytes) }.value
            val uncompressedSize = entry.bytes.size

            val compressed: ByteArray
            val method: Int
            if (entry.stored) {
                compressed = entry.bytes
                method = METHOD_STORED
            } else {
                val def = deflateRaw(entry.bytes)
                if (def.size < entry.bytes.size) {
                    compressed = def
                    method = METHOD_DEFLATED
                } else {
                    compressed = entry.bytes
                    method = METHOD_STORED
                }
            }

            val extraPadding = if (method == METHOD_STORED && entry.alignBytes > 1) {
                val dataStart = offset + 30L + nameBytes.size.toLong()
                val mod = (dataStart % entry.alignBytes.toLong()).toInt()
                val pad = if (mod == 0) 0 else entry.alignBytes - mod
                ByteArray(pad)
            } else {
                ByteArray(0)
            }

            val lfh = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(LOCAL_HEADER_SIG)
                putShort(VERSION_NEEDED.toShort())
                putShort((if (isUtf8) FLAG_UTF8 else 0).toShort())
                putShort(method.toShort())
                putShort(DOS_TIME.toShort())
                putShort(DOS_DATE.toShort())
                putInt(crc32.toInt())
                putInt(compressed.size)
                putInt(uncompressedSize)
                putShort(nameBytes.size.toShort())
                putShort(extraPadding.size.toShort())
            }.array()

            val localOffset = offset.toInt()
            out.write(lfh)
            out.write(nameBytes)
            if (extraPadding.isNotEmpty()) out.write(extraPadding)
            out.write(compressed)

            metas.add(
                WrittenEntryMeta(
                    nameBytes = nameBytes,
                    isUtf8 = isUtf8,
                    method = method,
                    crc = crc32,
                    compressedSize = compressed.size,
                    uncompressedSize = uncompressedSize,
                    localHeaderOffset = localOffset
                )
            )
            offset += 30L + nameBytes.size + extraPadding.size + compressed.size
        }

        val cdOffset = offset
        val cdStream = ByteArrayOutputStream()
        for (m in metas) {
            val cdh = ByteBuffer.allocate(46).order(ByteOrder.LITTLE_ENDIAN).apply {
                putInt(CENTRAL_DIR_SIG)
                putShort(VERSION_MADE_BY.toShort())
                putShort(VERSION_NEEDED.toShort())
                putShort((if (m.isUtf8) FLAG_UTF8 else 0).toShort())
                putShort(m.method.toShort())
                putShort(DOS_TIME.toShort())
                putShort(DOS_DATE.toShort())
                putInt(m.crc.toInt())
                putInt(m.compressedSize)
                putInt(m.uncompressedSize)
                putShort(m.nameBytes.size.toShort())
                putShort(0) // extra length
                putShort(0) // comment length
                putShort(0) // disk number start
                putShort(0) // internal attrs
                putInt(0)   // external attrs
                putInt(m.localHeaderOffset)
            }.array()
            cdStream.write(cdh)
            cdStream.write(m.nameBytes)
        }
        val cdBytes = cdStream.toByteArray()
        out.write(cdBytes)
        offset += cdBytes.size

        val eocdOffset = offset
        val eocd = ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(EOCD_SIG)
            putShort(0) // disk number
            putShort(0) // cd start disk
            putShort(metas.size.toShort())
            putShort(metas.size.toShort())
            putInt(cdBytes.size)
            putInt(cdOffset.toInt())
            putShort(0) // comment length
        }.array()
        out.write(eocd)
        offset += eocd.size
        out.flush()

        return WrittenApkArchive(
            centralDirectoryOffset = cdOffset,
            centralDirectorySize = cdBytes.size.toLong(),
            eocdOffset = eocdOffset,
            totalSize = offset
        )
    }

    private fun deflateRaw(input: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        try {
            deflater.setInput(input)
            deflater.finish()
            val out = ByteArrayOutputStream(input.size)
            val buf = ByteArray(16 * 1024)
            while (!deflater.finished()) {
                val count = deflater.deflate(buf)
                if (count <= 0 && deflater.needsInput()) break
                out.write(buf, 0, count)
            }
            return out.toByteArray()
        } finally {
            deflater.end()
        }
    }
}
