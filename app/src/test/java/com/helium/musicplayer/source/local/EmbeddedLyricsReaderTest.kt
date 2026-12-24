package com.helium.musicplayer.source.local

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class EmbeddedLyricsReaderTest {

    @Test
    fun `parseVorbisCommentBlock extracts LYRICS tag`() {
        val vendor = "reference libFLAC".toByteArray(Charsets.UTF_8)
        val comment1 = "TITLE=Demo".toByteArray(Charsets.UTF_8)
        val comment2 = "LYRICS=[00:01.00]Flac embedded lyric".toByteArray(Charsets.UTF_8)

        val buf = ByteBuffer.allocate(4 + vendor.size + 4 + 4 + comment1.size + 4 + comment2.size)
            .order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(vendor.size).put(vendor)
        buf.putInt(2)
        buf.putInt(comment1.size).put(comment1)
        buf.putInt(comment2.size).put(comment2)

        val extracted = EmbeddedLyricsReader.parseVorbisCommentBlock(buf.array())
        assertEquals("[00:01.00]Flac embedded lyric", extracted)
    }

    @Test
    fun `parseId3v2FramesForUslt extracts UTF-8 USLT frame`() {
        val body = ByteArrayOutputStream().apply {
            write(3) // UTF-8 encoding
            write("eng".toByteArray(Charsets.ISO_8859_1))
            write(0) // empty description terminator
            write("[00:02.00]ID3 embedded lyric".toByteArray(Charsets.UTF_8))
        }.toByteArray()

        val frame = ByteArrayOutputStream().apply {
            write("USLT".toByteArray(Charsets.ISO_8859_1))
            write(ByteBuffer.allocate(4).putInt(body.size).array())
            write(byteArrayOf(0, 0)) // flags
            write(body)
        }.toByteArray()

        val extracted = EmbeddedLyricsReader.parseId3v2FramesForUslt(frame, majorVersion = 3)
        assertEquals("[00:02.00]ID3 embedded lyric", extracted)
    }
}
