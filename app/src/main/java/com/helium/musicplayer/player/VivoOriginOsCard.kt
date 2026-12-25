package com.helium.musicplayer.player

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.media3.common.Player
import com.helium.musicplayer.core.model.LyricLine
import com.helium.musicplayer.core.model.Lyrics
import java.util.Locale

/**
 * Native protocol adapter for vivo / iQOO OriginOS「原子随身听」and「原子岛」(`com.vivo.musicwidgetmix`).
 *
 * Key protocol details verified on OriginOS:
 * 1. Manifest declares `com.vivo.musicwidgetmix.support.service` (with CATEGORY_DEFAULT) + `<queries>` for
 *    `com.vivo.musicwidgetmix`, and `onBind()` rewrites that action to `android.media.browse.MediaBrowserService`
 *    so Media3's `MediaLibraryService` accepts the bind.
 * 2. MediaMetadata extras MUST put `Long` values for `support_event` and `LOOP_MODE` so Media3's
 *    `LegacyConversions` preserves them when converting to platform `MediaMetadataCompat`.
 * 3. Lyrics are pushed via `MediaSession.setSessionExtras()` using the exact key names (including
 *    the upstream typos `meida` and `meidia`), and resent periodically while playing so the
 *    lock screen widget and Origin Island keep lyrics across redraws.
 * 4. Browse lists use fixed parent IDs: `vivomusicmix_current_list`, `vivomusicmix_favorite_list`,
 *    and `vivomusicmix_local_list` with pagination extras `vivomusicmix_key_media_page` and
 *    `vivomusicmix_key_has_more`.
 */
object VivoOriginOsCard {
    const val PACKAGE = "com.vivo.musicwidgetmix"
    const val SERVICE_ACTION = "com.vivo.musicwidgetmix.support.service"
    private const val BROWSER_SERVICE_ACTION = "android.media.browse.MediaBrowserService"

    const val ROOT_ID = "VIVO_MUSIC_MIX_ROOT"

    // Capability bitmask reported in MediaMetadata extras (Long): full bit0~11 = 4095L
    const val KEY_SUPPORT_EVENT = "vivomusicmix.media.metadata.support_event"
    private const val EVENT_PLAY_CONTROL = 1L
    private const val EVENT_MUSIC_INFO = 1L shl 1
    private const val EVENT_MUSIC_IMAGE = 1L shl 2
    private const val EVENT_LYRICS = 1L shl 3
    private const val EVENT_SEEK_POSITION = 1L shl 4
    private const val EVENT_CUSTOM_COLOR = 1L shl 5
    private const val EVENT_FAVORITE = 1L shl 6
    private const val EVENT_LOOP_MODE = 1L shl 7
    private const val EVENT_LIST_CURRENT = 1L shl 8
    private const val EVENT_LIST_FAVORITE = 1L shl 9
    private const val EVENT_LIST_LOCAL = 1L shl 10
    private const val EVENT_PLAY_INDEX = 1L shl 11

    const val SUPPORTED_EVENTS: Long =
        EVENT_PLAY_CONTROL or
            EVENT_MUSIC_INFO or
            EVENT_MUSIC_IMAGE or
            EVENT_LYRICS or
            EVENT_SEEK_POSITION or
            EVENT_CUSTOM_COLOR or
            EVENT_FAVORITE or
            EVENT_LOOP_MODE or
            EVENT_LIST_CURRENT or
            EVENT_LIST_FAVORITE or
            EVENT_LIST_LOCAL or
            EVENT_PLAY_INDEX

    // Lyrics extras keys (exact spelling including upstream typos "meida" and "meidia")
    const val EXTRA_KEY_ACTION = "vivomusicmix.meida.extra.key.action"
    const val ACTION_LRC_CHANGE = "vivomusicmix.extra.lrc_change"
    const val EXTRA_KEY_LYRIC = "vivomusicmix.extra.key.lyric"
    const val EXTRA_KEY_MEDIA_ID = "vivomusicmix.extra.key.meidia_id"
    const val KEY_UCAR_LYRICS_WHOLE = "ucar.media.metadata.LYRICS_WHOLE"

    // Loop mode sync & custom action
    const val ACTION_PLAY_MODE = "vivomusicmix.media.action.PLAY_MODE"
    const val KEY_LOOP_MODE = "vivomusicmix.media.metadata.LOOP_MODE"
    const val LOOP_MODE_LIST = 1
    const val LOOP_MODE_SINGLE = 2
    const val LOOP_MODE_RANDOM = 3

    // MediaBrowser list parent IDs & pagination keys
    const val LIST_CURRENT = "vivomusicmix_current_list"
    const val LIST_FAVORITE = "vivomusicmix_favorite_list"
    const val LIST_LOCAL = "vivomusicmix_local_list"
    const val KEY_PAGE = "vivomusicmix_key_media_page"
    const val KEY_HAS_MORE = "vivomusicmix_key_has_more"
    const val KEY_LIST = "vivomusicmix_key_list"
    const val EMPTY_LIST_MEDIA_ID = "vivomusicmix:empty"

    const val PAGE_SIZE = 50
    const val LYRICS_RESEND_INTERVAL_MS = 25_000L

    fun isVivoOrIqooDevice(manufacturer: String = Build.MANUFACTURER ?: ""): Boolean {
        val m = manufacturer.lowercase(Locale.ROOT)
        return m.contains("vivo") || m.contains("iqoo")
    }

    /**
     * Rewrites vivo's private discovery action to standard MediaBrowserService action so Media3's
     * MediaLibraryService returns its MediaBrowserServiceCompat IBinder.
     */
    fun browserIntent(intent: Intent?): Intent? {
        return if (intent?.action == SERVICE_ACTION) {
            Intent(intent).setAction(BROWSER_SERVICE_ACTION)
        } else {
            intent
        }
    }

    fun loopModeOf(shuffleEnabled: Boolean, repeatMode: Int): Int = when {
        shuffleEnabled -> LOOP_MODE_RANDOM
        repeatMode == Player.REPEAT_MODE_ONE -> LOOP_MODE_SINGLE
        else -> LOOP_MODE_LIST
    }

    /**
     * Maps vivo's loop mode integer (1=list, 2=single, 3=random) back to (shuffleEnabled, Media3 repeatMode).
     */
    fun playModesOf(loopMode: Int): Pair<Boolean, Int>? = when (loopMode) {
        LOOP_MODE_LIST -> false to Player.REPEAT_MODE_ALL
        LOOP_MODE_SINGLE -> false to Player.REPEAT_MODE_ONE
        LOOP_MODE_RANDOM -> true to Player.REPEAT_MODE_ALL
        else -> null
    }

    /**
     * Populates vivo capability mask and loop mode as Longs so Media3 retains them in MediaMetadataCompat.
     */
    fun applyMetadataExtras(extras: Bundle, shuffleEnabled: Boolean, repeatMode: Int) {
        extras.putLong(KEY_SUPPORT_EVENT, SUPPORTED_EVENTS)
        extras.putLong(KEY_LOOP_MODE, loopModeOf(shuffleEnabled, repeatMode).toLong())
    }

    /**
     * Formats synced lyrics into standard whole-song LRC (`[mm:ss.xx]text`) accepted by vivo's LRC parser.
     */
    fun formatLyricsAsLrc(lyrics: Lyrics?): String? {
        if (lyrics == null || lyrics.isEmpty) return null
        val synced = lyrics.syncedLines
        if (synced.isNotEmpty()) {
            return formatSyncedLinesAsLrc(synced)
        }
        val plain = lyrics.plainText?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return plain
    }

    fun formatSyncedLinesAsLrc(lines: List<LyricLine>): String? {
        val valid = lines.filter { it.timestampMs >= 0L && it.text.isNotBlank() }
        if (valid.isEmpty()) return null
        return valid.joinToString("\n") { line ->
            val totalCs = line.timestampMs / 10L
            val minutes = totalCs / 6000L
            val seconds = (totalCs / 100L) % 60L
            val centis = totalCs % 100L
            val cleanText = line.text.replace('\n', ' ').trim()
            "[%02d:%02d.%02d]%s".format(Locale.ROOT, minutes, seconds, centis, cleanText)
        }
    }

    fun lyricsExtras(mediaId: String, lrc: String): Bundle = Bundle().apply {
        putString(EXTRA_KEY_ACTION, ACTION_LRC_CHANGE)
        putString(EXTRA_KEY_LYRIC, lrc)
        putString(EXTRA_KEY_MEDIA_ID, mediaId)
    }

    fun isVivoListId(parentId: String): Boolean {
        return parentId == LIST_CURRENT || parentId == LIST_FAVORITE || parentId == LIST_LOCAL
    }
}
