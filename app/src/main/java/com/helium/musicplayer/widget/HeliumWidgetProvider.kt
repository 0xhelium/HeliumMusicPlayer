package com.helium.musicplayer.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.helium.musicplayer.HeliumApplication
import com.helium.musicplayer.MainActivity
import com.helium.musicplayer.R
import com.helium.musicplayer.core.model.PlaybackUiState

class HeliumWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_PLAY_PAUSE = "com.helium.musicplayer.widget.ACTION_PLAY_PAUSE"
        const val ACTION_NEXT = "com.helium.musicplayer.widget.ACTION_NEXT"
        const val ACTION_PREV = "com.helium.musicplayer.widget.ACTION_PREV"

        fun updateAllWidgets(context: Context, state: PlaybackUiState) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, HeliumWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            val views = buildRemoteViews(context, state)
            ids.forEach { id -> manager.updateAppWidget(id, views) }
        }

        private fun buildRemoteViews(context: Context, state: PlaybackUiState): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_player)
            val track = state.currentTrack
            views.setTextViewText(R.id.widget_title, track?.title ?: "Helium Music")
            views.setTextViewText(
                R.id.widget_subtitle,
                if (track != null) "${track.artist} · ${track.sourceName}" else "点击播放本地与远程音乐"
            )
            views.setImageViewResource(
                R.id.widget_play_pause,
                if (state.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            )

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPi = PendingIntent.getActivity(
                context,
                100,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openAppPi)
            views.setOnClickPendingIntent(R.id.widget_prev, actionPendingIntent(context, ACTION_PREV, 101))
            views.setOnClickPendingIntent(R.id.widget_play_pause, actionPendingIntent(context, ACTION_PLAY_PAUSE, 102))
            views.setOnClickPendingIntent(R.id.widget_next, actionPendingIntent(context, ACTION_NEXT, 103))
            return views
        }

        private fun actionPendingIntent(context: Context, action: String, reqCode: Int): PendingIntent {
            val intent = Intent(context, HeliumWidgetProvider::class.java).apply {
                this.action = action
            }
            return PendingIntent.getBroadcast(
                context,
                reqCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val app = context.applicationContext as? HeliumApplication ?: return
        val state = app.container.playbackController.state.value
        val views = buildRemoteViews(context, state)
        appWidgetIds.forEach { id -> appWidgetManager.updateAppWidget(id, views) }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val action = intent.action ?: return
        if (action != ACTION_PLAY_PAUSE && action != ACTION_NEXT && action != ACTION_PREV) return
        val app = context.applicationContext as? HeliumApplication ?: return
        val pendingResult = goAsync()
        app.container.playbackController.handleWidgetAction(action) {
            pendingResult.finish()
        }
    }
}
