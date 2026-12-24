package com.helium.musicplayer.source.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalFolderFilterTest {

    @Test
    fun normalizeFolderPath_stripsExternalStoragePrefixes() {
        assertEquals("Music/FLAC", LocalMusicSource.normalizeFolderPath("/storage/emulated/0/Music/FLAC/"))
        assertEquals("Download/Songs", LocalMusicSource.normalizeFolderPath("/sdcard/Download/Songs"))
        assertEquals("Music/Jay", LocalMusicSource.normalizeFolderPath("Music/Jay/"))
    }

    @Test
    fun folderMatchesRule_matchesExactAndSubfoldersOnly() {
        assertTrue(LocalMusicSource.folderMatchesRule("Music/FLAC", "Music/FLAC"))
        assertTrue(LocalMusicSource.folderMatchesRule("Music/FLAC/JayChou", "Music/FLAC"))
        assertTrue(LocalMusicSource.folderMatchesRule("/storage/emulated/0/Music/FLAC/Live", "music/flac"))
        assertFalse(LocalMusicSource.folderMatchesRule("Music/FLAC2", "Music/FLAC"))
        assertFalse(LocalMusicSource.folderMatchesRule("Recordings/Call", "Music/FLAC"))
    }
}
