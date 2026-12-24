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
            localizePresetName(eq.getPresetName(idx.toShort()).orEmpty())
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

    companion object {
        fun localizePresetName(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return "默认"
            return when (trimmed.lowercase()) {
                "normal", "default" -> "标准"
                "classical" -> "古典"
                "dance" -> "舞曲"
                "flat" -> "平直"
                "folk" -> "民谣"
                "heavy metal", "metal" -> "重金属"
                "hip hop", "hip-hop", "hiphop" -> "嘻哈"
                "jazz" -> "爵士"
                "pop" -> "流行"
                "rock" -> "摇滚"
                "fx booster", "fx boost" -> "音效增强"
                "acoustic" -> "原声"
                "bass boost", "bass booster", "deep" -> "低音增强"
                "treble boost", "treble booster" -> "高音增强"
                "vocal", "vocal boost", "voice" -> "人声增强"
                "electronic", "electronica" -> "电子"
                "r&b", "rnb" -> "节奏布鲁斯"
                "latin" -> "拉丁"
                "lounge" -> "沙发音乐"
                "piano" -> "钢琴"
                "spoken word", "podcast" -> "播客 / 朗诵"
                "small speakers" -> "小扬声器"
                "custom" -> "自定义"
                else -> trimmed
            }
        }
    }
}
