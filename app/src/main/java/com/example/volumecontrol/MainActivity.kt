package com.example.volumecontrol

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var audio: AudioManager
    private val volumeBars = mutableMapOf<Int, SeekBar>()
    private val volumeLabels = mutableMapOf<Int, Pair<String, TextView>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }

        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
        }
        root.addView(TextView(this).apply { text = "Volume Control"; textSize = 26f })
        root.addView(TextView(this).apply {
            text = "Set a limit (max %) for each volume. Volume can never go above it, even with the phone buttons."
            setPadding(0, pad / 2, 0, pad)
        })

        for ((name, stream) in Limits.streams) {
            root.addView(TextView(this).apply {
                text = name; textSize = 18f; setPadding(0, pad, 0, 0)
            })

            // Volume slider
            val volLabel = TextView(this)
            val volBar = SeekBar(this).apply {
                max = audio.getStreamMaxVolume(stream)
                progress = audio.getStreamVolume(stream)
            }
            volumeBars[stream] = volBar
            volumeLabels[stream] = name to volLabel
            volBar.setOnSeekBarChangeListener(simpleListener { value, sb ->
                val limit = Limits.maxStep(this, audio, stream)
                var v = value
                if (v > limit) { v = limit; sb.progress = limit }
                try { audio.setStreamVolume(stream, v, 0) }
                catch (e: SecurityException) { requestDndAccess() }
                updateVolLabel(stream)
            })

            // Limit slider (10%..100%)
            val capLabel = TextView(this)
            val current = Limits.get(this, stream)
            val capBar = SeekBar(this).apply { max = 90; progress = current - 10 }
            capLabel.text = "Limit: $current%"
            capBar.setOnSeekBarChangeListener(simpleListener { value, _ ->
                val pct = value + 10
                Limits.set(this, stream, pct)
                capLabel.text = "Limit: $pct%"
                Limits.enforce(this, audio)
                volBar.progress = audio.getStreamVolume(stream)
                updateVolLabel(stream)
                syncService()
            })

            root.addView(volLabel); root.addView(volBar)
            root.addView(capLabel); root.addView(capBar)
            updateVolLabel(stream)
        }

        // Bass cut (reduces distortion on bass-heavy videos)
        root.addView(TextView(this).apply {
            text = "Bass cut (for loud, bass-heavy reels)"; textSize = 18f; setPadding(0, pad * 2, 0, 0)
        })
        val bassLabel = TextView(this)
        val bassNow = Limits.getBass(this)
        bassLabel.text = if (bassNow == 0) "Off" else "Cut: $bassNow%"
        val bassBar = SeekBar(this).apply { max = 100; progress = bassNow }
        bassBar.setOnSeekBarChangeListener(simpleListener { value, _ ->
            Limits.setBass(this, value)
            bassLabel.text = if (value == 0) "Off" else "Cut: $value%"
            syncService()
        })
        root.addView(bassLabel); root.addView(bassBar)

        // Ringer mode buttons
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, pad * 2, 0, 0)
        }
        row.addView(modeButton("Normal", AudioManager.RINGER_MODE_NORMAL))
        row.addView(modeButton("Vibrate", AudioManager.RINGER_MODE_VIBRATE))
        row.addView(modeButton("Silent", AudioManager.RINGER_MODE_SILENT))
        root.addView(row)

        setContentView(ScrollView(this).apply { addView(root) })
        syncService()
    }

    override fun onResume() {
        super.onResume()
        for ((stream, bar) in volumeBars) {
            bar.progress = audio.getStreamVolume(stream)
            updateVolLabel(stream)
        }
    }

    private fun updateVolLabel(stream: Int) {
        val (name, label) = volumeLabels[stream] ?: return
        label.text = "Volume: ${audio.getStreamVolume(stream)}/${audio.getStreamMaxVolume(stream)}"
    }

    private fun syncService() {
        val i = Intent(this, VolumeLimitService::class.java)
        if (Limits.anyActive(this)) {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
        } else {
            stopService(i)
        }
    }

    private fun simpleListener(onChange: (Int, SeekBar) -> Unit) =
        object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar, value: Int, fromUser: Boolean) {
                if (fromUser) onChange(value, sb)
            }
            override fun onStartTrackingTouch(sb: SeekBar) {}
            override fun onStopTrackingTouch(sb: SeekBar) {}
        }

    private fun modeButton(text: String, mode: Int) = Button(this).apply {
        this.text = text
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        setOnClickListener {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (mode != AudioManager.RINGER_MODE_NORMAL && !nm.isNotificationPolicyAccessGranted) {
                requestDndAccess()
            } else {
                try {
                    audio.ringerMode = mode
                    Toast.makeText(context, "$text mode on", Toast.LENGTH_SHORT).show()
                } catch (e: SecurityException) { requestDndAccess() }
            }
        }
    }

    private fun requestDndAccess() {
        Toast.makeText(this, "Please allow Do Not Disturb access for this app", Toast.LENGTH_LONG).show()
        startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
    }
}
