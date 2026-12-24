package com.helium.musicplayer.player

import android.media.audiofx.Equalizer
import com.helium.musicplayer.core.model.EqualizerBandState
import com.helium.musicplayer.core.model.EqualizerUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class EqualizerController {

    private var equalizer: Equalizer? = null
    private var attachedSessionId: Int = 0

    private val _state = MutableStateFlow(EqualizerUiState())
    val state: StateFlow<EqualizerUiState> = _state.asStateFlow()

    @Synchronized
    fun attachToSession(audioSessionId: Int) {
        if (audioSessionId <= 0 || audioSessionId == attachedSessionId) return
        release()
        runCatching {
            val eq = Equalizer(0, audioSessionId)
            equalizer = eq
            attachedSessionId = audioSessionId
            publishState(eq)
        }.onFailure {
            _state.value = EqualizerUiState(available = false)
        }
    }

    @Synchronized
    fun setEnabled(enabled: Boolean) {
        val eq = equalizer ?: return
        runCatching {
            eq.enabled = enabled
            publishState(eq)
        }
    }

    @Synchronized
    fun selectPreset(presetIndex: Int) {
        val eq = equalizer ?: return
        runCatching {
            if (presetIndex in 0 until eq.numberOfPresets.toInt()) {
                eq.usePreset(presetIndex.toShort())
                eq.enabled = true
                publishState(eq)
            }
        }
    }

    @Synchronized
    fun setBandLevel(bandIndex: Int, levelMb: Int) {
        val eq = equalizer ?: return
        runCatching {
            val range = eq.bandLevelRange
            val clamped = levelMb.coerceIn(range[0].toInt(), range[1].toInt()).toShort()
            eq.setBandLevel(bandIndex.toShort(), clamped)
            eq.enabled = true
            publishState(eq, overridePresetIndex = -1)
        }
    }

    @Synchronized
    fun release() {
        runCatching { equalizer?.release() }
        equalizer = null
        attachedSessionId = 0
    }

    private fun publishState(eq: Equalizer, overridePresetIndex: Int? = null) {
        val numBands = eq.numberOfBands.toInt()
        val range = eq.bandLevelRange
        val minMb = range[0].toInt()
        val maxMb = range[1].toInt()
        val bands = (0 until numBands).map { idx ->
            EqualizerBandState(
                bandIndex = idx,
                centerFreqHz = eq.getCenterFreq(idx.toShort()) / 1000,
                minLevelMb = minMb,
                maxLevelMb = maxMb,
                currentLevelMb = eq.getBandLevel(idx.toShort()).toInt()
            )
        }
        val numPresets = eq.numberOfPresets.toInt()
        val presets = (0 until numPresets).map { idx ->
            eq.getPresetName(idx.toShort()).orEmpty()
        }
        val presetIdx = overridePresetIndex ?: runCatching { eq.currentPreset.toInt() }.getOrDefault(-1)
        _state.value = EqualizerUiState(
            available = true,
            enabled = eq.enabled,
            presetIndex = presetIdx,
            presets = presets,
            bands = bands
        )
    }
}
