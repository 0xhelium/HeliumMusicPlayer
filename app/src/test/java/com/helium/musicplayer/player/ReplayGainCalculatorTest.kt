package com.helium.musicplayer.player

import com.helium.musicplayer.core.model.ReplayGainMode
import com.helium.musicplayer.core.model.SourceType
import com.helium.musicplayer.core.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplayGainCalculatorTest {

    private val sampleTrack = Track(
        id = "nd:1",
        sourceId = "nd",
        sourceType = SourceType.NAVIDROME,
        sourceName = "Navidrome",
        remoteId = "1",
        title = "Song",
        artist = "Artist",
        album = "Album",
        streamUrl = "https://example.com/stream",
        replayGainTrackDb = -6.0f,
        replayGainAlbumDb = -3.0f,
        replayGainPeak = 0.95f
    )

    @Test
    fun `off mode returns full unity volume`() {
        val res = ReplayGainCalculator.computeVolume(sampleTrack, ReplayGainMode.OFF)
        assertEquals(1.0f, res.linearVolume, 0.001f)
        assertNull(res.appliedGainDb)
    }

    @Test
    fun `track mode attenuates -6 dB to approx 0_501`() {
        val res = ReplayGainCalculator.computeVolume(sampleTrack, ReplayGainMode.TRACK)
        assertEquals(0.501f, res.linearVolume, 0.01f)
        assertEquals(-6.0f, res.appliedGainDb!!, 0.001f)
    }

    @Test
    fun `album mode attenuates -3 dB to approx 0_708`() {
        val res = ReplayGainCalculator.computeVolume(sampleTrack, ReplayGainMode.ALBUM)
        assertEquals(0.708f, res.linearVolume, 0.01f)
        assertEquals(-3.0f, res.appliedGainDb!!, 0.001f)
    }
}
