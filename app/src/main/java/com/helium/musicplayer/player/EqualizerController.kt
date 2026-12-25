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
        private val EXACT_PRESET_MAP: Map<String, String> = mapOf(
            "normal" to "标准",
            "default" to "标准",
            "standard" to "标准",
            "off" to "关闭",
            "none" to "无",
            "flat" to "平直",
            "balanced" to "均衡",
            "classical" to "古典",
            "classic" to "经典",
            "dance" to "舞曲",
            "folk" to "民谣",
            "heavy metal" to "重金属",
            "metal" to "金属",
            "hip hop" to "嘻哈",
            "hiphop" to "嘻哈",
            "rap" to "说唱",
            "jazz" to "爵士",
            "pop" to "流行",
            "rock" to "摇滚",
            "soft rock" to "轻摇滚",
            "classic rock" to "经典摇滚",
            "hard rock" to "硬摇滚",
            "alternative" to "另类摇滚",
            "indie" to "独立音乐",
            "punk" to "朋克",
            "grunge" to "垃圾摇滚",
            "fx booster" to "音效增强",
            "fx boost" to "音效增强",
            "acoustic" to "原声",
            "unplugged" to "不插电",
            "bass" to "重低音",
            "bass boost" to "低音增强",
            "bass booster" to "低音增强",
            "bass reducer" to "低音减弱",
            "mega bass" to "超重低音",
            "super bass" to "超重低音",
            "extra bass" to "重低音增强",
            "full bass" to "饱满低音",
            "deep" to "深沉低音",
            "deep bass" to "深沉低音",
            "treble" to "高音",
            "treble boost" to "高音增强",
            "treble booster" to "高音增强",
            "treble reducer" to "高音减弱",
            "full treble" to "明亮高音",
            "full bass and treble" to "高低音增强",
            "full bass & treble" to "高低音增强",
            "bass and treble" to "高低音增强",
            "bass & treble" to "高低音增强",
            "vocal" to "人声",
            "vocal boost" to "人声增强",
            "vocal booster" to "人声增强",
            "clear voice" to "清晰人声",
            "voice" to "人声增强",
            "speech" to "语音",
            "spoken" to "朗诵",
            "spoken word" to "播客 / 朗诵",
            "podcast" to "播客",
            "audiobook" to "有声书",
            "news" to "新闻",
            "electronic" to "电子",
            "electronica" to "电子",
            "edm" to "电子舞曲",
            "techno" to "科技舞曲",
            "house" to "浩室舞曲",
            "trance" to "迷幻舞曲",
            "dubstep" to "回响贝斯",
            "disco" to "迪斯科",
            "r&b" to "节奏布鲁斯",
            "rnb" to "节奏布鲁斯",
            "r and b" to "节奏布鲁斯",
            "soul" to "灵魂乐",
            "funk" to "放克",
            "blues" to "蓝调",
            "country" to "乡村",
            "reggae" to "雷鬼",
            "ska" to "斯卡",
            "latin" to "拉丁",
            "lounge" to "沙发音乐",
            "chill" to "舒缓放松",
            "ambient" to "氛围音乐",
            "piano" to "钢琴",
            "live" to "现场",
            "club" to "俱乐部",
            "party" to "派对",
            "hall" to "音乐厅",
            "large hall" to "大型音乐厅",
            "concert" to "演唱会",
            "concert hall" to "音乐厅",
            "stadium" to "体育馆",
            "arena" to "演艺厅",
            "theater" to "影院",
            "theatre" to "影院",
            "cinema" to "影院",
            "movie" to "电影",
            "movies" to "电影",
            "studio" to "录音室",
            "game" to "游戏",
            "gaming" to "游戏",
            "small speakers" to "小扬声器",
            "small speaker" to "小扬声器",
            "headphones" to "耳机优化",
            "headphone" to "耳机优化",
            "earphone" to "耳机优化",
            "car" to "车载模式",
            "outdoor" to "户外模式",
            "home" to "居家模式",
            "night" to "夜间模式",
            "sleep" to "助眠柔音",
            "soft" to "柔和",
            "warm" to "温暖",
            "bright" to "清亮",
            "clear" to "清澈",
            "loudness" to "响度增强",
            "surround" to "环绕声",
            "hifi" to "高保真",
            "hi fi" to "高保真",
            "acg" to "二次元",
            "k pop" to "韩语流行",
            "kpop" to "韩语流行",
            "j pop" to "日语流行",
            "jpop" to "日语流行",
            "custom" to "自定义",
            "user" to "自定义"
        )

        private val TOKEN_TRANSLATIONS: Map<String, String> = mapOf(
            "bass" to "低音",
            "treble" to "高音",
            "vocal" to "人声",
            "voice" to "人声",
            "boost" to "增强",
            "booster" to "增强",
            "reducer" to "减弱",
            "reduce" to "减弱",
            "rock" to "摇滚",
            "pop" to "流行",
            "jazz" to "爵士",
            "classical" to "古典",
            "classic" to "经典",
            "dance" to "舞曲",
            "electronic" to "电子",
            "metal" to "金属",
            "heavy" to "重",
            "soft" to "柔和",
            "deep" to "深沉",
            "mega" to "超重",
            "super" to "超级",
            "extra" to "额外",
            "full" to "饱满",
            "clear" to "清晰",
            "warm" to "温暖",
            "bright" to "明亮",
            "live" to "现场",
            "hall" to "音乐厅",
            "large" to "大型",
            "small" to "小型",
            "concert" to "演唱会",
            "studio" to "录音室",
            "club" to "俱乐部",
            "party" to "派对",
            "theater" to "影院",
            "theatre" to "影院",
            "movie" to "电影",
            "game" to "游戏",
            "music" to "音乐",
            "acoustic" to "原声",
            "folk" to "民谣",
            "blues" to "蓝调",
            "country" to "乡村",
            "latin" to "拉丁",
            "piano" to "钢琴",
            "speaker" to "扬声器",
            "speakers" to "扬声器",
            "headphone" to "耳机",
            "headphones" to "耳机",
            "surround" to "环绕",
            "custom" to "自定义",
            "user" to "自定义",
            "preset" to "预设",
            "mode" to "模式",
            "fx" to "音效",
            "and" to "与"
        )

        fun localizePresetName(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return "标准"
            // If already contains CJK characters, keep as-is
            if (trimmed.any { it.code in 0x4E00..0x9FFF }) return trimmed

            val normalized = trimmed
                .replace('_', ' ')
                .replace('-', ' ')
                .replace('/', ' ')
                .replace(Regex("\\s+"), " ")
                .lowercase()

            EXACT_PRESET_MAP[normalized]?.let { return it }
            EXACT_PRESET_MAP[trimmed.lowercase()]?.let { return it }

            // Handle numbered variants like "User 1", "Custom 2", "Preset 3"
            val numberedMatch = Regex("^(user|custom|preset)\\s*(\\d+)$").matchEntire(normalized)
            if (numberedMatch != null) {
                val label = if (numberedMatch.groupValues[1] == "preset") "预设" else "自定义"
                return "$label ${numberedMatch.groupValues[2]}"
            }

            // Token-based fallback translation for compound OEM preset names
            val tokens = normalized.split(' ').filter { it.isNotBlank() }
            if (tokens.isNotEmpty()) {
                val translated = tokens.map { token ->
                    if (token == "&") "与"
                    else if (token.all { it.isDigit() }) token
                    else TOKEN_TRANSLATIONS[token] ?: return trimmed
                }
                return translated.joinToString("")
            }
            return trimmed
        }
    }
}
