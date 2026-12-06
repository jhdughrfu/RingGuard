package com.ringguard.app

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var audio: AudioManager
    private lateinit var settings: RingSettings
    private val handler = Handler(Looper.getMainLooper())
    private var testRingtone: Ringtone? = null

    private lateinit var statusCard: LinearLayout
    private lateinit var headline: TextView
    private lateinit var volText: TextView
    private lateinit var modeText: TextView
    private lateinit var monitorText: TextView
    private lateinit var volumeBar: ProgressBar
    private lateinit var toggleBtn: Button
    private lateinit var minLabel: TextView
    private lateinit var dndBtn: Button
    private lateinit var testBtn: Button
    private lateinit var history: TextView

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        audio = getSystemService(AUDIO_SERVICE) as AudioManager
        settings = RingSettings(this)

        statusCard = findViewById(R.id.statusCard)
        headline = findViewById(R.id.statusHeadline)
        volText = findViewById(R.id.statusVolume)
        modeText = findViewById(R.id.statusMode)
        monitorText = findViewById(R.id.statusMonitor)
        volumeBar = findViewById(R.id.volumeBar)
        toggleBtn = findViewById(R.id.toggleButton)
        minLabel = findViewById(R.id.minLabel)
        dndBtn = findViewById(R.id.dndButton)
        testBtn = findViewById(R.id.testButton)
        history = findViewById(R.id.historyText)

        val seek = findViewById<SeekBar>(R.id.minSeek)
        seek.progress = settings.minPercent
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                if (!fromUser) return
                // seekbar min attr is api 26+ only on some skins, just clamp here
                var v = value
                if (v < RingSettings.MIN_ALLOWED_PERCENT) {
                    v = RingSettings.MIN_ALLOWED_PERCENT
                    bar.progress = v
                }
                settings.minPercent = v
                refresh()
            }
            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) { poke() }
        })

        val autoSw = findViewById<Switch>(R.id.autoRestoreSwitch)
        autoSw.isChecked = settings.autoRestore
        autoSw.setOnCheckedChangeListener { _, on ->
            settings.autoRestore = on
            poke()
        }
        findViewById<Switch>(R.id.fixSilentSwitch).apply {
            isChecked = settings.fixSilent
            setOnCheckedChangeListener { _, on -> settings.fixSilent = on; poke() }
        }

        toggleBtn.setOnClickListener {
            if (RingMonitorService.running) RingMonitorService.stop(this)
            else {
                askNotifPermission()
                RingMonitorService.start(this)
            }
            handler.postDelayed({ refresh() }, 200)
        }

        dndBtn.setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
        testBtn.setOnClickListener { toggleTest() }

        // was on before but process got killed
        if (settings.monitoring && !RingMonitorService.running) {
            RingMonitorService.start(this)
        }
        askNotifPermission()
    }

    override fun onResume() {
        super.onResume()
        handler.post(tick)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }

    override fun onDestroy() {
        testRingtone?.stop()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // re-runs check in the service
    private fun poke() {
        if (RingMonitorService.running) RingMonitorService.start(this)
    }

    private fun askNotifPermission() {
        if (Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    private fun toggleTest() {
        val playing = testRingtone
        if (playing != null && playing.isPlaying) {
            playing.stop()
            testBtn.text = "Play test ringtone"
            return
        }
        var uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_RINGTONE)
        if (uri == null) uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        testRingtone = RingtoneManager.getRingtone(this, uri)
        testRingtone?.play()
        testBtn.text = "Stop test ringtone"
        // TODO: this can stop a ringtone started by a 2nd tap early, whatever
        handler.postDelayed({
            testRingtone?.stop()
            testBtn.text = "Play test ringtone"
        }, 6000)
    }

    private fun refresh() {
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_RING)
        val vol = audio.getStreamVolume(AudioManager.STREAM_RING)
        val mode = audio.ringerMode
        val required = settings.requiredStep(audio)
        val on = RingMonitorService.running

        val ok = mode == AudioManager.RINGER_MODE_NORMAL && vol >= required
        if (ok) {
            headline.text = "✔ Ringtone is loud enough"
            statusCard.setBackgroundColor(Color.parseColor("#2E7D32"))
        } else {
            headline.text = "⚠ Ringtone is too quiet"
            statusCard.setBackgroundColor(Color.parseColor("#C62828"))
        }

        volText.text = "Volume: " + RingMonitorService.pct(vol, max) + "  (step $vol of $max)"
        volumeBar.max = max
        volumeBar.progress = vol
        modeText.text = "Sound mode: ${RingMonitorService.modeName(mode)}"
        monitorText.text = if (on) "Protection is ON" else "Protection is OFF"
        toggleBtn.text = if (on) "Stop protecting my ringtone" else "Start protecting my ringtone"
        minLabel.text = "Keep the ringtone at least: ${settings.minPercent}%  (step $required of $max)"

        val granted = getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
        dndBtn.visibility = if (granted) View.GONE else View.VISIBLE

        val n = settings.correctionCount
        if (n == 0) {
            history.text = "No corrections needed yet."
        } else {
            history.text = "Corrections made: $n\nLast: ${settings.lastCorrection} (" +
                RingMonitorService.formatTime(settings.lastCorrectionAt) + ")"
        }
    }
}
