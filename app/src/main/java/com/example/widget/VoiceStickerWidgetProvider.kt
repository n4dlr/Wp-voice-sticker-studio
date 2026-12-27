package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.VoiceStickerApp
import com.example.domain.model.Sticker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Android Home Screen widget displaying up to 4 favorite (or most recent) voice stickers
 * for instant one-tap audio playback without opening the full studio.
 */
class VoiceStickerWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        scope.launch {
            try {
                val stickers = loadWidgetStickers(context)
                appWidgetIds.forEach { widgetId ->
                    updateSingleWidget(context, appWidgetManager, widgetId, stickers)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_PLAY_STICKER -> {
                val stickerId = intent.getStringExtra(EXTRA_STICKER_ID) ?: return
                val appContext = context.applicationContext
                val pendingResult = goAsync()
                scope.launch {
                    try {
                        val app = appContext as? VoiceStickerApp ?: return@launch
                        val sticker = runCatching {
                            app.container.stickerRepository.getById(stickerId)
                        }.getOrNull() ?: return@launch
                        val audioPath = sticker.audioPath ?: return@launch
                        if (!isConfinedToDir(audioPath, app.container.storageManager.audioDir)) {
                            WidgetPlaybackController.stop {
                                refreshAllWidgets(appContext)
                            }
                            return@launch
                        }
                        WidgetPlaybackController.togglePlay(appContext, stickerId, audioPath) {
                            refreshAllWidgets(appContext)
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            ACTION_STOP_AUDIO -> {
                val appContext = context.applicationContext
                val pendingResult = goAsync()
                scope.launch {
                    try {
                        WidgetPlaybackController.stop {
                            refreshAllWidgets(appContext)
                        }
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            ACTION_REFRESH -> {
                val mgr = AppWidgetManager.getInstance(context)
                val ids = mgr.getAppWidgetIds(ComponentName(context, VoiceStickerWidgetProvider::class.java))
                if (ids.isNotEmpty()) {
                    onUpdate(context, mgr, ids)
                }
            }
        }
    }

    private suspend fun loadWidgetStickers(context: Context): List<Sticker> {
        val app = context.applicationContext as? VoiceStickerApp ?: return emptyList()
        return runCatching {
            app.container.stickerRepository.getTopWidgetStickers(4)
        }.getOrDefault(emptyList())
    }

    private fun updateSingleWidget(
        context: Context,
        manager: AppWidgetManager,
        widgetId: Int,
        stickers: List<Sticker>
    ) {
        val views = RemoteViews(context.packageName, R.layout.widget_voice_stickers)
        val playingId = WidgetPlaybackController.playingStickerId

        // Open studio intent
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            context,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_open_btn, openPending)
        views.setOnClickPendingIntent(R.id.widget_title, openPending)

        // Stop playback button
        val stopIntent = Intent(context, VoiceStickerWidgetProvider::class.java).apply {
            action = ACTION_STOP_AUDIO
        }
        val stopPending = PendingIntent.getBroadcast(
            context,
            99,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_stop_btn, stopPending)

        if (playingId != null) {
            val activeName = stickers.firstOrNull { it.id == playingId }?.name ?: "Voice Sticker"
            views.setTextViewText(R.id.widget_status, "Playing: $activeName")
            views.setViewVisibility(R.id.widget_stop_btn, View.VISIBLE)
        } else {
            views.setTextViewText(R.id.widget_status, "Tap to play")
            views.setViewVisibility(R.id.widget_stop_btn, View.GONE)
        }

        if (stickers.isEmpty()) {
            views.setViewVisibility(R.id.widget_empty_text, View.VISIBLE)
            views.setViewVisibility(R.id.widget_slots_row, View.GONE)
            views.setOnClickPendingIntent(R.id.widget_empty_text, openPending)
        } else {
            views.setViewVisibility(R.id.widget_empty_text, View.GONE)
            views.setViewVisibility(R.id.widget_slots_row, View.VISIBLE)

            val slotIds = intArrayOf(R.id.widget_slot_0, R.id.widget_slot_1, R.id.widget_slot_2, R.id.widget_slot_3)
            val imgIds = intArrayOf(R.id.widget_img_0, R.id.widget_img_1, R.id.widget_img_2, R.id.widget_img_3)
            val labelIds = intArrayOf(R.id.widget_label_0, R.id.widget_label_1, R.id.widget_label_2, R.id.widget_label_3)

            for (i in 0 until 4) {
                val sticker = stickers.getOrNull(i)
                if (sticker == null || sticker.audioPath.isNullOrBlank()) {
                    views.setViewVisibility(slotIds[i], View.INVISIBLE)
                    continue
                }
                views.setViewVisibility(slotIds[i], View.VISIBLE)
                val starPrefix = if (sticker.isFavorite) "★ " else ""
                val isPlaying = sticker.id == playingId
                views.setTextViewText(
                    labelIds[i],
                    if (isPlaying) "■ Stop" else "$starPrefix${sticker.name.take(10)}"
                )

                val thumb = decodeWidgetThumb(sticker.previewPath) ?: decodeWidgetThumb(sticker.whatsappWebpPath)
                if (thumb != null) {
                    views.setImageViewBitmap(imgIds[i], thumb)
                } else {
                    views.setImageViewResource(imgIds[i], R.mipmap.ic_launcher_round)
                }

                val playIntent = Intent(context, VoiceStickerWidgetProvider::class.java).apply {
                    action = ACTION_PLAY_STICKER
                    putExtra(EXTRA_STICKER_ID, sticker.id)
                }
                val playPending = PendingIntent.getBroadcast(
                    context,
                    100 + widgetId * 10 + i,
                    playIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(slotIds[i], playPending)
            }
        }

        manager.updateAppWidget(widgetId, views)
    }

    private fun decodeWidgetThumb(path: String): Bitmap? {
        val file = File(path)
        if (!file.exists() || file.length() == 0L) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 128 || bounds.outHeight / sample > 128) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        }.getOrNull()
    }

    companion object {
        const val ACTION_PLAY_STICKER = "com.example.widget.ACTION_PLAY_STICKER"
        const val ACTION_STOP_AUDIO = "com.example.widget.ACTION_STOP_AUDIO"
        const val ACTION_REFRESH = "com.example.widget.ACTION_REFRESH"
        const val EXTRA_STICKER_ID = "extra_sticker_id"

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        internal fun isConfinedToDir(path: String, allowedDir: File): Boolean {
            if (path.isBlank()) return false
            return runCatching {
                val root = allowedDir.canonicalPath + File.separator
                val target = File(path)
                target.isFile && target.canonicalPath.startsWith(root)
            }.getOrDefault(false)
        }

        fun refreshAllWidgets(context: Context) {
            val intent = Intent(context, VoiceStickerWidgetProvider::class.java).apply {
                action = ACTION_REFRESH
            }
            context.sendBroadcast(intent)
        }

        fun requestPinWidget(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
            val mgr = AppWidgetManager.getInstance(context)
            if (!mgr.isRequestPinAppWidgetSupported) return false
            val provider = ComponentName(context, VoiceStickerWidgetProvider::class.java)
            return mgr.requestPinAppWidget(provider, null, null)
        }
    }
}
