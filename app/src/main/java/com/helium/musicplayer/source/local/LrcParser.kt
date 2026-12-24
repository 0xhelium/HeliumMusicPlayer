package com.helium.musicplayer.source.local

import com.helium.musicplayer.core.model.LyricLine
import com.helium.musicplayer.core.model.Lyrics
import kotlin.math.abs

/**
 * Parses standard & bilingual LRC files (multi-timestamp lines, [offset:ms], and
 * same-timestamp translation lines merged into [LyricLine.secondaryText]).
 */
object LrcParser {
    private val timeTagRegex = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val offsetRegex = Regex("""\[offset:\s*(-?\d+)\s*]""", RegexOption.IGNORE_CASE)
    private val metadataTagRegex = Regex("""^\[[a-zA-Z]+:.*]$""")

    fun parse(rawText: String?): Lyrics? {
        if (rawText.isNullOrBlank()) return null

        var offsetMs = 0L
        val rawSynced = mutableListOf<Pair<Long, String>>()
        val plainLines = mutableListOf<String>()

        rawText.lineSequence().forEach { originalLine ->
            val trimmed = originalLine.trim()
            if (trimmed.isEmpty()) return@forEach

            val offsetMatch = offsetRegex.matchEntire(trimmed)
            if (offsetMatch != null) {
                offsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                return@forEach
            }

            val matches = timeTagRegex.findAll(trimmed).toList()
            if (matches.isNotEmpty()) {
                val lyricText = timeTagRegex.replace(trimmed, "").trim()
                for (match in matches) {
                    val minutes = match.groupValues[1].toLongOrNull() ?: continue
                    val seconds = match.groupValues[2].toLongOrNull() ?: continue
                    val fractionRaw = match.groupValues[3]
                    val millis = when (fractionRaw.length) {
                        0 -> 0L
                        1 -> (fractionRaw.toLongOrNull() ?: 0L) * 100L
                        2 -> (fractionRaw.toLongOrNull() ?: 0L) * 10L
                        else -> fractionRaw.take(3).toLongOrNull() ?: 0L
                    }
                    val timestamp = ((minutes * 60L + seconds) * 1000L + millis - offsetMs)
                        .coerceAtLeast(0L)
                    if (lyricText.isNotEmpty()) {
                        rawSynced += timestamp to lyricText
                    }
                }
            } else if (!metadataTagRegex.matches(trimmed)) {
                plainLines += trimmed
            }
        }

        val sorted = rawSynced.sortedBy { it.first }
        val merged = mutableListOf<LyricLine>()
        for ((ts, text) in sorted) {
            val prev = merged.lastOrNull()
            if (prev != null && abs(prev.timestampMs - ts) <= 30L && prev.secondaryText == null && prev.text != text) {
                merged[merged.lastIndex] = prev.copy(secondaryText = text)
            } else {
                merged += LyricLine(timestampMs = ts, text = text)
            }
        }

        val plain = plainLines.joinToString("\n").takeIf { it.isNotBlank() }
        return if (merged.isEmpty() && plain == null) {
            null
        } else {
            Lyrics(syncedLines = merged, plainText = plain)
        }
    }
}
