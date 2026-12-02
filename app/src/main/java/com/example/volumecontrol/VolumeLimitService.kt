package com.example.volumecontrol

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.media.AudioManager
import android.media.audiofx.Equalizer
import android.widget.Toast
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings

class VolumeLimitService : Service() {

    private lateinit var audio: AudioManager
    private var registered = false
    private var eq: Equalizer? = null

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = Limits.enforce(this@VolumeLimitService, audio)
    }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = Limits.enforce(context, audio)
    }

    override fun onCreate() {
        super.onCreate()
        audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Limits.anyActive(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        startAsForeground()
        if (!registered) {
            contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, observer)
            registerReceiver(receiver, IntentFilter("android.media.VOLUME_CHANGED_ACTION"))
            registered = true
        }
        Limits.enforce(this, audio)
        applyBassCut()
        return START_STICKY
    }

    /** Lowers the low-frequency bands of the global audio output. */
    private fun applyBassCut() {
        val cut = Limits.getBass(this)
        try {
            if (cut == 0) {
                eq?.release(); eq = null
                return
            }
            if (eq == null) eq = Equalizer(0, 0)
            val e = eq ?: return
            e.enabled = true
            val minLevel = e.bandLevelRange[0].toInt()
            for (band in 0 until e.numberOfBands) {
                val centerHz = e.getCenterFreq(band.toShort()) / 1000
                val level = when {
                    centerHz < 150 -> minLevel * cut / 100
                    centerHz < 400 -> minLevel * cut / 200
                    else -> 0
                }
                e.setBandLevel(band.toShort(), level.toShort())
            }
        } catch (t: Throwable) {
            eq = null
            Toast.makeText(this, "This phone does not allow the bass-cut equalizer", Toast.LENGTH_LONG).show()
        }
    }

    private fun startAsForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel("limit", "Volume limit", NotificationManager.IMPORTANCE_LOW)
            )
            Notification.Builder(this, "limit")
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }
        val n = builder
            .setContentTitle("Volume limit is active")
            .setContentText("Keeping your volume under the limits you set")
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
    }

    override fun onDestroy() {
        eq?.release(); eq = null
        if (registered) {
            contentResolver.unregisterContentObserver(observer)
            unregisterReceiver(receiver)
            registered = false
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
