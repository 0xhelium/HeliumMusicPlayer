package com.helium.musicplayer.core.util

import java.nio.charset.Charset

/**
 * Lightweight offline Chinese Pinyin initial matcher backed by GBK/GB2312 Level-1
 * phonetic boundaries (3,755 common Hanzi), allowing instant searches like "zjl" -> "周杰伦".
 */
object PinyinMatcher {

    private val gbkCharset: Charset? = runCatching { Charset.forName("GBK") }.getOrNull()

    private val SEC_POS_BOUNDS = intArrayOf(
        1601, 1637, 1833, 2078, 2274, 2302, 2433, 2594, 2787,
        3106, 3212, 3472, 3635, 3722, 3730, 3858, 4027, 4086,
        4390, 4558, 4684, 4925, 5249, 5590
    )

    private val FIRST_LETTERS = charArrayOf(
        'a', 'b', 'c', 'd', 'e', 'f', 'g', 'h', 'j',
        'k', 'l', 'm', 'n', 'o', 'p', 'q', 'r', 's',
        't', 'w', 'x', 'y', 'z'
    )

    // Supplementary initials for frequent GB2312 Level-2 and Traditional Chinese characters
    // commonly seen in Chinese singer / song / album names (e.g., 陈奕迅 -> cyx, 陶喆 -> tz, 周杰倫 -> zjl).
    private val EXTRA_HANZI_INITIALS: Map<Char, Char> = mapOf(
        // Level-2 Simplified (very common in artist/track names)
        '奕' to 'y', '喆' to 'z', '祎' to 'y', '玥' to 'y', '岚' to 'l', '琦' to 'q',
        '萱' to 'x', '琪' to 'q', '昊' to 'h', '烨' to 'y', '宸' to 'c', '曦' to 'x',
        '轩' to 'x', '梓' to 'z', '沐' to 'm', '晞' to 'x', '窦' to 'd', '庾' to 'y',
        '甄' to 'z', '玮' to 'w', '雯' to 'w', '潇' to 'x', '笙' to 's', '栀' to 'z',
        '茗' to 'm', '瑾' to 'j', '瑜' to 'y', '璇' to 'x', '璐' to 'l', '珺' to 'j',
        '婧' to 'j', '嫣' to 'y', '妤' to 'y', '涵' to 'h', '熙' to 'x', '铭' to 'm',
        '泽' to 'z', '霖' to 'l', '睿' to 'r', '炫' to 'x', '煜' to 'y', '鸿' to 'h',
        '箫' to 'x', '筝' to 'z', '铃' to 'l', '铛' to 'd', '朦' to 'm', '胧' to 'l',
        '缥' to 'p', '缈' to 'm', '萦' to 'y', '徜' to 'c', '徉' to 'y', '邂' to 'x',
        '逅' to 'h', '缱' to 'q', '绻' to 'q', '怅' to 'c', '炽' to 'c', '甦' to 's',
        '皎' to 'j', '璀' to 'c', '璨' to 'c', '熠' to 'y', '暧' to 'a', '醺' to 'x',
        '蜕' to 't', '茧' to 'j', '刹' to 'c', '须' to 'x', '臾' to 'y', '澜' to 'l',
        '漪' to 'y', '瀚' to 'h', '穹' to 'q', '寰' to 'h', '羁' to 'j', '绊' to 'b',
        '眸' to 'm', '皓' to 'h', '翩' to 'p', '袅' to 'n', '珏' to 'j', '珉' to 'm',
        '翊' to 'y', '栩' to 'x', '斐' to 'f', '宥' to 'y', '霆' to 't', '曜' to 'y',
        '岑' to 'c', '汐' to 'x', '澈' to 'c', '梵' to 'f', '谧' to 'm', '聆' to 'l',
        '弦' to 'x', '籁' to 'l', '阙' to 'q', '殇' to 's', '烬' to 'j', '萤' to 'y',
        // Common Traditional Chinese characters in Hong Kong / Taiwan music libraries
        '陳' to 'c', '張' to 'z', '劉' to 'l', '黃' to 'h', '趙' to 'z', '吳' to 'w',
        '許' to 'x', '楊' to 'y', '孫' to 's', '馬' to 'm', '羅' to 'l', '謝' to 'x',
        '葉' to 'y', '盧' to 'l', '蘇' to 's', '韋' to 'w', '蔣' to 'j', '蕭' to 'x',
        '譚' to 't', '鍾' to 'z', '關' to 'g', '鄭' to 'z', '馮' to 'f', '鄧' to 'd',
        '傑' to 'j', '倫' to 'l', '駿' to 'j', '榮' to 'r', '彥' to 'y', '詠' to 'y',
        '詩' to 's', '穎' to 'y', '瑋' to 'w', '鴻' to 'h', '銘' to 'm', '澤' to 'z',
        '軒' to 'x', '燁' to 'y', '禕' to 'y', '嵐' to 'l', '竇' to 'd', '樂' to 'l',
        '愛' to 'a', '夢' to 'm', '風' to 'f', '雲' to 'y', '戀' to 'l', '煙' to 'y',
        '紅' to 'h', '藍' to 'l', '綠' to 'l', '無' to 'w', '盡' to 'j', '傷' to 's',
        '聽' to 't', '說' to 's', '給' to 'g', '過' to 'g', '來' to 'l', '開' to 'k',
        '時' to 's', '間' to 'j', '歲' to 's', '華' to 'h', '麗' to 'l', '靜' to 'j',
        '遠' to 'y', '飛' to 'f', '動' to 'd', '歡' to 'h', '聲' to 's', '韻' to 'y',
        '詞' to 'c', '懷' to 'h', '舊' to 'j', '歸' to 'g', '鄉' to 'x', '島' to 'd',
        '嶼' to 'y', '橋' to 'q', '樓' to 'l', '燈' to 'd', '獨' to 'd', '擁' to 'y',
        '願' to 'y', '記' to 'j', '憶' to 'y', '斷' to 'd', '錯' to 'c', '別' to 'b',
        '離' to 'l', '淚' to 'l', '溫' to 'w', '燦' to 'c', '爛' to 'l', '綻' to 'z',
        '軌' to 'g', '跡' to 'j', '尋' to 'x', '覓' to 'm', '嘆' to 't', '憂' to 'y',
        '鬱' to 'y', '單' to 'd', '銀' to 'y', '滄' to 'c', '塵' to 'c', '瑤' to 'y',
        '輝' to 'h', '龍' to 'l', '鳳' to 'f', '鶴' to 'h', '鳴' to 'm', '轉' to 'z',
        '揚' to 'y', '繞' to 'r', '蒼' to 'c', '飄' to 'p', '純' to 'c', '馳' to 'c',
        '騰' to 't', '潔' to 'j', '淪' to 'l', '贖' to 's', '變' to 'b', '恆' to 'h',
        '瞬' to 's', '彈' to 't', '鏡' to 'j', '虛' to 'x', '滅' to 'm', '湧' to 'y',
        '輪' to 'l', '迴' to 'h', '緣' to 'y', '諾' to 'n', '牽' to 'q', '掛' to 'g',
        '絕' to 'j', '傾' to 'q', '驚' to 'j', '畫' to 'h', '餘' to 'y', '陽' to 'y',
        '難' to 'n', '晴' to 'q', '國' to 'g', '會' to 'h', '這' to 'z', '個' to 'g',
        '為' to 'w', '麼' to 'm', '與' to 'y', '點' to 'd', '實' to 's',
        '際' to 'j', '還' to 'h', '對' to 'd', '錯' to 'c', '當' to 'd', '從' to 'c',
        '後' to 'h', '經' to 'j', '過' to 'g', '裡' to 'l', '邊' to 'b', '頭' to 't',
        '見' to 'j', '長' to 'c', '門' to 'm', '電' to 'd', '話' to 'h', '語' to 'y'
    )

    fun firstLetterOf(ch: Char): Char? {
        if (ch in 'a'..'z' || ch in '0'..'9') return ch
        if (ch in 'A'..'Z') return ch.lowercaseChar()
        EXTRA_HANZI_INITIALS[ch]?.let { return it }
        if (ch.code < 0x4E00 || ch.code > 0x9FFF) return null
        val charset = gbkCharset ?: return null
        val bytes = ch.toString().toByteArray(charset)
        if (bytes.size < 2) return null
        val sec = (bytes[0].toInt() and 0xFF) - 160
        val pos = (bytes[1].toInt() and 0xFF) - 160
        if (sec < 16 || sec > 55) return null
        val code = sec * 100 + pos
        for (i in 0 until FIRST_LETTERS.size) {
            if (code >= SEC_POS_BOUNDS[i] && code < SEC_POS_BOUNDS[i + 1]) {
                return FIRST_LETTERS[i]
            }
        }
        return null
    }

    fun toInitials(text: String): String {
        if (text.isBlank()) return ""
        val sb = StringBuilder(text.length)
        for (ch in text) {
            firstLetterOf(ch)?.let { sb.append(it) }
        }
        return sb.toString()
    }

    fun matches(text: String?, query: String): Boolean {
        if (text.isNullOrBlank()) return false
        val q = query.trim()
        if (q.isEmpty()) return true
        if (text.contains(q, ignoreCase = true)) return true
        val compactQuery = q.lowercase().filter { it.isLetterOrDigit() }
        if (compactQuery.isEmpty()) return false
        val initials = toInitials(text)
        return initials.contains(compactQuery)
    }
}
