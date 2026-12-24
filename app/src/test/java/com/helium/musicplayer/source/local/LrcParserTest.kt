package com.helium.musicplayer.source.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcParserTest {

    @Test
    fun `parse extracts synced timestamps, multi-tag lines, and ignores metadata`() {
        val raw = """
            [ar:Test Artist]
            [ti:Test Song]
            [offset:500]
            [00:01.50]Hello world
            [00:10.00][00:25.25]Repeated chorus
        """.trimIndent()

        val lyrics = LrcParser.parse(raw)
        assertNotNull(lyrics)
        assertTrue(lyrics!!.isSynced)
        assertEquals(3, lyrics.syncedLines.size)
        assertEquals(1000L, lyrics.syncedLines[0].timestampMs)
        assertEquals("Hello world", lyrics.syncedLines[0].text)
        assertEquals(9500L, lyrics.syncedLines[1].timestampMs)
        assertEquals("Repeated chorus", lyrics.syncedLines[1].text)
        assertEquals(24750L, lyrics.syncedLines[2].timestampMs)
    }

    @Test
    fun `parse merges same-timestamp bilingual translation lines`() {
        val raw = """
            [00:05.00]Hello darkness my old friend
            [00:05.00]你好，黑暗，我的老朋友
        """.trimIndent()

        val lyrics = LrcParser.parse(raw)
        assertNotNull(lyrics)
        assertEquals(1, lyrics!!.syncedLines.size)
        assertEquals("Hello darkness my old friend", lyrics.syncedLines[0].text)
        assertEquals("你好，黑暗，我的老朋友", lyrics.syncedLines[0].secondaryText)
    }

    @Test
    fun `parse falls back to plain text for unsynced lyrics`() {
        val lyrics = LrcParser.parse("Line 1\nLine 2")
        assertNotNull(lyrics)
        assertFalse(lyrics!!.isSynced)
        assertEquals("Line 1\nLine 2", lyrics.plainText)
    }
}
