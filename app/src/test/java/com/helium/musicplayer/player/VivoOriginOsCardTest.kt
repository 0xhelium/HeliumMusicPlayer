package com.helium.musicplayer.player

import androidx.media3.common.Player
import com.helium.musicplayer.core.model.LyricLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VivoOriginOsCardTest {

    @Test
    fun loopModeConversions_roundTripAllThreeOriginOsModes() {
        assertEquals(VivoOriginOsCard.LOOP_MODE_LIST, VivoOriginOsCard.loopModeOf(false, Player.REPEAT_MODE_ALL))
        assertEquals(VivoOriginOsCard.LOOP_MODE_LIST, VivoOriginOsCard.loopModeOf(false, Player.REPEAT_MODE_OFF))
        assertEquals(VivoOriginOsCard.LOOP_MODE_SINGLE, VivoOriginOsCard.loopModeOf(false, Player.REPEAT_MODE_ONE))
        assertEquals(VivoOriginOsCard.LOOP_MODE_RANDOM, VivoOriginOsCard.loopModeOf(true, Player.REPEAT_MODE_ONE))

        assertEquals(false to Player.REPEAT_MODE_ALL, VivoOriginOsCard.playModesOf(VivoOriginOsCard.LOOP_MODE_LIST))
        assertEquals(false to Player.REPEAT_MODE_ONE, VivoOriginOsCard.playModesOf(VivoOriginOsCard.LOOP_MODE_SINGLE))
        assertEquals(true to Player.REPEAT_MODE_ALL, VivoOriginOsCard.playModesOf(VivoOriginOsCard.LOOP_MODE_RANDOM))
        assertNull(VivoOriginOsCard.playModesOf(99))
    }

    @Test
    fun formatSyncedLinesAsLrc_producesStandardTwoDigitCentisecondLrc() {
        val lines = listOf(
            LyricLine(0L, "前奏"),
            LyricLine(12_340L, "第一句歌词"),
            LyricLine(65_090L, "第二句\n换行")
        )
        val lrc = VivoOriginOsCard.formatSyncedLinesAsLrc(lines)
        assertEquals(
            "[00:00.00]前奏\n[00:12.34]第一句歌词\n[01:05.09]第二句 换行",
            lrc
        )
    }

    @Test
    fun protocolConstants_preserveExactVivoKeyNamesAndCapabilities() {
        // Exact upstream key spelling (including meida / meidia)
        assertEquals("vivomusicmix.meida.extra.key.action", VivoOriginOsCard.EXTRA_KEY_ACTION)
        assertEquals("vivomusicmix.extra.key.meidia_id", VivoOriginOsCard.EXTRA_KEY_MEDIA_ID)
        assertEquals("vivomusicmix.extra.lrc_change", VivoOriginOsCard.ACTION_LRC_CHANGE)
        assertEquals("vivomusicmix.extra.key.lyric", VivoOriginOsCard.EXTRA_KEY_LYRIC)

        // Capability mask matches full vivo OriginOS capability bitmask (4095 = 0xFFF)
        assertEquals(4095L, VivoOriginOsCard.SUPPORTED_EVENTS)
        assertEquals("ucar.media.metadata.LYRICS_WHOLE", VivoOriginOsCard.KEY_UCAR_LYRICS_WHOLE)
        assertTrue((VivoOriginOsCard.SUPPORTED_EVENTS and 8L) != 0L)
        assertTrue((VivoOriginOsCard.SUPPORTED_EVENTS and 64L) != 0L)
        assertTrue((VivoOriginOsCard.SUPPORTED_EVENTS and 128L) != 0L)
        assertTrue((VivoOriginOsCard.SUPPORTED_EVENTS and 256L) != 0L)
        assertTrue((VivoOriginOsCard.SUPPORTED_EVENTS and 512L) != 0L)
        assertTrue((VivoOriginOsCard.SUPPORTED_EVENTS and 1024L) != 0L)

        assertTrue(VivoOriginOsCard.isVivoOrIqooDevice("vivo"))
        assertTrue(VivoOriginOsCard.isVivoOrIqooDevice("iQOO"))
        assertFalse(VivoOriginOsCard.isVivoOrIqooDevice("Xiaomi"))
    }

    @Test
    fun defaultPlayerCommands_isDistinctFromEmptySentinel() {
        val defaultCmds = androidx.media3.session.MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
        val emptyCmds = Player.Commands.EMPTY
        org.junit.Assert.assertNotNull(defaultCmds)
        org.junit.Assert.assertNotSame(emptyCmds, defaultCmds)
    }

    @Test
    fun equalizerLocalizePresetName_mapsStandardAndOemPresetsToChinese() {
        assertEquals("标准", EqualizerController.localizePresetName("Normal"))
        assertEquals("古典", EqualizerController.localizePresetName("Classical"))
        assertEquals("摇滚", EqualizerController.localizePresetName("Rock"))
        assertEquals("流行", EqualizerController.localizePresetName("Pop"))
        assertEquals("低音增强", EqualizerController.localizePresetName("Bass Boost"))
        assertEquals("轻摇滚", EqualizerController.localizePresetName("Soft_Rock"))
        assertEquals("大型音乐厅", EqualizerController.localizePresetName("Large Hall"))
        assertEquals("高低音增强", EqualizerController.localizePresetName("Full Bass & Treble"))
        assertEquals("现场", EqualizerController.localizePresetName("Live"))
        assertEquals("耳机优化", EqualizerController.localizePresetName("Headphones"))
        assertEquals("超重低音", EqualizerController.localizePresetName("Mega-Bass"))
        assertEquals("自定义 1", EqualizerController.localizePresetName("User 1"))
        assertEquals("预设 2", EqualizerController.localizePresetName("Preset 2"))
        assertEquals("自定义音效", EqualizerController.localizePresetName("自定义音效"))
    }
}
