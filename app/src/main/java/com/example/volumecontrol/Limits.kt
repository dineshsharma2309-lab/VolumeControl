package com.example.volumecontrol

import android.content.Context
import android.media.AudioManager

object Limits {
    val streams = listOf(
        "Media (bottom speaker)" to AudioManager.STREAM_MUSIC,
        "Ring (bottom speaker)" to AudioManager.STREAM_RING,
        "Notifications" to AudioManager.STREAM_NOTIFICATION,
        "Alarm" to AudioManager.STREAM_ALARM,
        "Call (top / ear speaker)" to AudioManager.STREAM_VOICE_CALL
    )

    private fun prefs(c: Context) = c.getSharedPreferences("limits", Context.MODE_PRIVATE)

    fun get(c: Context, stream: Int): Int = prefs(c).getInt("cap_$stream", 100)

    fun set(c: Context, stream: Int, percent: Int) {
        prefs(c).edit().putInt("cap_$stream", percent).apply()
    }

    /** Bass cut strength, 0 (off) to 100 (strongest). */
    fun getBass(c: Context): Int = prefs(c).getInt("bass_cut", 0)
    fun setBass(c: Context, v: Int) { prefs(c).edit().putInt("bass_cut", v).apply() }

    fun anyActive(c: Context) = streams.any { get(c, it.second) < 100 } || getBass(c) > 0

    /** Highest allowed volume step for a stream. */
    fun maxStep(c: Context, audio: AudioManager, stream: Int): Int {
        val max = audio.getStreamMaxVolume(stream)
        val pct = get(c, stream)
        return (max * pct / 100).coerceAtLeast(1).coerceAtMost(max)
    }

    /** Pushes any stream that is above its limit back down. */
    fun enforce(c: Context, audio: AudioManager) {
        for ((_, stream) in streams) {
            if (get(c, stream) >= 100) continue
            val limit = maxStep(c, audio, stream)
            if (audio.getStreamVolume(stream) > limit) {
                try { audio.setStreamVolume(stream, limit, 0) } catch (_: SecurityException) {}
            }
        }
    }
}
