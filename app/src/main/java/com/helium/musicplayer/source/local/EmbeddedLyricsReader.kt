package com.helium.musicplayer.source.local

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset

/**
 * Lightweight pure-Kotlin reader for embedded lyrics in FLAC (Vorbis Comment LYRICS / UNSYNCEDLYRICS)
 * and MP3 (ID3v2.3 / ID3v2.4 USLT frames).
 */
object EmbeddedLyricsReader {

    fun readEmbeddedLyrics(file: File): String? {
        if (!file.exists() || !file.canRead() || file.length() < 16L) return null
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val magic = ByteArray(4)
                raf.readFully(magic)
                when {
                    magic[0] == 'f'.code.toByte() && magic[1] == 'L'.code.toByte() &&
                        magic[2] == 'a'.code.toByte() && magic[3] == 'C'.code.toByte() ->
                        readFlacVorbisLyrics(raf)

                    magic[0] == 'I'.code.toByte() && magic[1] == 'D'.code.toByte() &&
                        magic[2] == '3'.code.toByte() ->
                        readId3v2UsltLyrics(raf)

                    else -> null
                }
            }
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun readFlacVorbisLyrics(raf: RandomAccessFile): String? {
        raf.seek(4L)
        while (raf.filePointer + 4 <= raf.length()) {
            val header = ByteArray(4)
            raf.readFully(header)
            val isLast = (header[0].toInt() and 0x80) != 0
            val blockType = header[0].toInt() and 0x7F
            val length = ((header[1].toInt() and 0xFF) shl 16) or
                ((header[2].toInt() and 0xFF) shl 8) or
                (header[3].toInt() and 0xFF)
            if (length < 0 || raf.filePointer + length > raf.length()) break

            if (blockType == 4 && length <= 2 * 1024 * 1024) {
                val block = ByteArray(length)
                raf.readFully(block)
                return parseVorbisCommentBlock(block)
            } else {
                raf.seek(raf.filePointer + length)
            }
            if (isLast) break
        }
        return null
    }

    internal fun parseVorbisCommentBlock(data: ByteArray): String? {
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        if (buf.remaining() < 8) return null
        val vendorLen = buf.int
        if (vendorLen < 0 || vendorLen > buf.remaining()) return null
        buf.position(buf.position() + vendorLen)
        if (buf.remaining() < 4) return null
        val commentCount = buf.int
        repeat(commentCount.coerceAtMost(500)) {
            if (buf.remaining() < 4) return null
            val len = buf.int
            if (len < 0 || len > buf.remaining()) return null
            val bytes = ByteArray(len)
            buf.get(bytes)
            val entry = String(bytes, Charsets.UTF_8)
            val eq = entry.indexOf('=')
            if (eq > 0) {
                val key = entry.substring(0, eq).uppercase()
                if (key == "LYRICS" || key == "UNSYNCEDLYRICS" || key == "SYLT") {
                    val value = entry.substring(eq + 1).trim()
                    if (value.isNotEmpty()) return value
                }
            }
        }
        return null
    }

    private fun readId3v2UsltLyrics(raf: RandomAccessFile): String? {
        raf.seek(3L)
        val headerRest = ByteArray(7)
        raf.readFully(headerRest)
        val majorVersion = headerRest[0].toInt() and 0xFF
        if (majorVersion != 3 && majorVersion != 4) return null
        val tagSize = syncSafeInt(headerRest[3], headerRest[4], headerRest[5], headerRest[6])
        if (tagSize <= 0 || tagSize > 4 * 1024 * 1024) return null
        val tagBytes = ByteArray(tagSize.coerceAtMost((raf.length() - 10L).toInt()))
        raf.readFully(tagBytes)
        return parseId3v2FramesForUslt(tagBytes, majorVersion)
    }

    internal fun parseId3v2FramesForUslt(tagBytes: ByteArray, majorVersion: Int): String? {
        var pos = 0
        while (pos + 10 <= tagBytes.size) {
            if (tagBytes[pos] == 0.toByte()) break
            val frameId = String(tagBytes, pos, 4, Charsets.ISO_8859_1)
            val frameSize = if (majorVersion == 4) {
                syncSafeInt(tagBytes[pos + 4], tagBytes[pos + 5], tagBytes[pos + 6], tagBytes[pos + 7])
            } else {
                ((tagBytes[pos + 4].toInt() and 0xFF) shl 24) or
                    ((tagBytes[pos + 5].toInt() and 0xFF) shl 16) or
                    ((tagBytes[pos + 6].toInt() and 0xFF) shl 8) or
                    (tagBytes[pos + 7].toInt() and 0xFF)
            }
            pos += 10
            if (frameSize <= 0 || pos + frameSize > tagBytes.size) break
            if (frameId == "USLT" && frameSize > 5) {
                val encoding = tagBytes[pos].toInt() and 0xFF
                // Skip encoding (1 byte) + language (3 bytes)
                val bodyStart = pos + 4
                val bodyEnd = pos + frameSize
                val (charset, nullSize) = when (encoding) {
                    1 -> Charsets.UTF_16 to 2
                    2 -> Charsets.UTF_16BE to 2
                    3 -> Charsets.UTF_8 to 1
                    else -> Charsets.ISO_8859_1 to 1
                }
                val textStart = skipNullTerminated(tagBytes, bodyStart, bodyEnd, nullSize)
                if (textStart < bodyEnd) {
                    return decodeCleaned(tagBytes, textStart, bodyEnd - textStart, charset)
                }
            }
            pos += frameSize
        }
        return null
    }

    private fun skipNullTerminated(bytes: ByteArray, start: Int, end: Int, nullSize: Int): Int {
        var i = start
        if (nullSize == 2) {
            while (i + 1 < end) {
                if (bytes[i] == 0.toByte() && bytes[i + 1] == 0.toByte()) {
                    return i + 2
                }
                i += 2
            }
        } else {
            while (i < end) {
                if (bytes[i] == 0.toByte()) {
                    return i + 1
                }
                i++
            }
        }
        return start
    }

    private fun decodeCleaned(bytes: ByteArray, offset: Int, len: Int, charset: Charset): String {
        return String(bytes, offset, len, charset)
            .replace("\u0000", "")
            .trim()
    }

    private fun syncSafeInt(b0: Byte, b1: Byte, b2: Byte, b3: Byte): Int {
        return ((b0.toInt() and 0x7F) shl 21) or
            ((b1.toInt() and 0x7F) shl 14) or
            ((b2.toInt() and 0x7F) shl 7) or
            (b3.toInt() and 0x7F)
    }
}
