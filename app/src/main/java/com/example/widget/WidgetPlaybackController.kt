package com.example.widget

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import java.io.File

/**
 * Lightweight singleton MediaPlayer controller for one-tap Home Screen widget playback.
 * Safely stops/releases any previous clip and cleans up on completion or error.
 */
object WidgetPlaybackController {

    private var player: MediaPlayer? = null

    @Volatile
    var playingStickerId: String? = null
        private set

    fun togglePlay(
        context: Context,
        stickerId: String,
        audioPath: String,
        onStateChanged: () -> Unit
    ) {
        if (playingStickerId == stickerId && player != null) {
            stop(onStateChanged)
            return
        }
        val file = File(audioPath)
        if (!file.exists() || file.length() == 0L) {
            stop(onStateChanged)
            return
        }

        stopInternal()
        runCatching {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    stopInternal()
                    onStateChanged()
                }
                setOnErrorListener { _, _, _ ->
                    stopInternal()
                    onStateChanged()
                    true
                }
                prepare()
                start()
            }
            player = mp
            playingStickerId = stickerId
            onStateChanged()
        }.onFailure {
            stopInternal()
            onStateChanged()
        }
    }

    fun stop(onStateChanged: (() -> Unit)? = null) {
        stopInternal()
        onStateChanged?.invoke()
    }

    private fun stopInternal() {
        runCatching {
            player?.let { mp ->
                if (mp.isPlaying) mp.stop()
                mp.release()
            }
        }
        player = null
        playingStickerId = null
    }
}
