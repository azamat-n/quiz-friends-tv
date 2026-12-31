package com.example.tvquiz

import android.content.Context
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.ArrayDeque

class QuizVoice(private val context: Context) {
    private val handler = Handler(Looper.getMainLooper())
    private val preferences = context.getSharedPreferences("announcer", Context.MODE_PRIVATE)
    private var player: MediaPlayer? = null
    private val recordings = context.assets.list("voice").orEmpty().toSet()
    val available: Boolean get() = recordings.isNotEmpty()
    private val pending = ArrayDeque<String>()
    private var active = false
    var enabled = preferences.getBoolean("enabled", true)
        private set

    fun toggle() {
        enabled = !enabled
        preferences.edit().putBoolean("enabled", enabled).apply()
        if (!enabled) stop()
    }

    fun resume() {
        active = true
    }

    fun pause() {
        active = false
        handler.removeCallbacksAndMessages(null)
        stop()
    }

    private fun stop() {
        pending.clear()
        player?.release()
        player = null
    }

    fun announce(clips: List<String>) {
        if (!available) return
        handler.post {
            stop()
            if (active && enabled) {
                clips.filterTo(pending) { "$it.m4a" in recordings }
                playNext()
            }
        }
    }

    private fun playNext() {
        val clip = pending.poll() ?: return
        val current = MediaPlayer()
        player = current
        fun finish() {
            if (player !== current) return
            current.release()
            player = null
            playNext()
        }
        try {
            context.assets.openFd("voice/$clip.m4a").use {
                current.setDataSource(it.fileDescriptor, it.startOffset, it.length)
            }
            current.setOnPreparedListener {
                if (player === current) {
                    if ((clip.startsWith("a_") || clip == "five_left") && it.duration > 4400) {
                        runCatching { it.playbackParams = it.playbackParams.setSpeed(it.duration / 4400f) }
                    }
                    it.start()
                    Log.d("QuizVoice", "Started $clip")
                }
            }
            current.setOnCompletionListener { finish() }
            current.setOnErrorListener { _, what, extra ->
                Log.w("QuizVoice", "Playback failed: $clip ($what, $extra)")
                finish()
                true
            }
            current.prepareAsync()
        } catch (e: Exception) {
            Log.w("QuizVoice", "Cannot play $clip", e)
            finish()
        }
    }
}
