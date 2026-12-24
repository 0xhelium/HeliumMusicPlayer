package com.helium.musicplayer.player

import com.helium.musicplayer.core.model.ReplayGainMode
import com.helium.musicplayer.core.model.Track
import kotlin.math.pow

object ReplayGainCalculator {

    data class GainResult(
        val linearVolume: Float,
        val appliedGainDb: Float?
    )

    fun computeVolume(track: Track?, mode: ReplayGainMode): GainResult {
        if (track == null || mode == ReplayGainMode.OFF) {
            return GainResult(linearVolume = 1.0f, appliedGainDb = null)
        }
        val gainDb = when (mode) {
            ReplayGainMode.TRACK -> track.replayGainTrackDb ?: track.replayGainAlbumDb
            ReplayGainMode.ALBUM -> track.replayGainAlbumDb ?: track.replayGainTrackDb
            ReplayGainMode.OFF -> null
        } ?: return GainResult(linearVolume = 1.0f, appliedGainDb = null)

        val clampedDb = gainDb.coerceIn(-18f, 6f)
        var linear = 10.0.pow(clampedDb / 20.0).toFloat()
        val peak = track.replayGainPeak
        if (peak != null && peak > 0f && linear * peak > 1.0f) {
            linear = 1.0f / peak
        }
        return GainResult(
            linearVolume = linear.coerceIn(0.05f, 1.0f),
            appliedGainDb = clampedDb
        )
    }
}
