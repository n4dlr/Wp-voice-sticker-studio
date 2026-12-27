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

    private val lock = Any()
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
        val shouldStopOnly = synchronized(lock) {
            playingStickerId == stickerId && player != null
        }
        if (shouldStopOnly) {
            stop(onStateChanged)
            return
        }

        val file = File(audioPath)
        if (!file.isFile || file.length() == 0L) {
            stop(onStateChanged)
            return
        }

        stopInternal()
        var started = false
        runCatching {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(file.absolutePath)
                setOnCompletionListener { completed ->
                    val released = synchronized(lock) {
                        if (player === completed) {
                            releaseUnlocked()
                            true
                        } else {
                            false
                        }
                    }
                    if (released) onStateChanged()
                }
                setOnErrorListener { failed, _, _ ->
                    val released = synchronized(lock) {
                        if (player === failed) {
                            releaseUnlocked()
                            true
                        } else {
                            false
                        }
                    }
                    if (released) onStateChanged()
                    true
                }
                prepare()
                start()
            }
            synchronized(lock) {
                releaseUnlocked()
                player = mp
                playingStickerId = stickerId
            }
            started = true
        }.onFailure {
            stopInternal()
        }
        if (started) {
            onStateChanged()
        } else {
            onStateChanged()
        }
    }

    fun stop(onStateChanged: (() -> Unit)? = null) {
        stopInternal()
        onStateChanged?.invoke()
    }

    private fun stopInternal() {
        synchronized(lock) {
            releaseUnlocked()
        }
    }

    private fun releaseUnlocked() {
        val mp = player
        player = null
        playingStickerId = null
        if (mp != null) {
            runCatching {
                if (mp.isPlaying) mp.stop()
            }
            runCatching {
                mp.release()
            }
        }
    }
}
