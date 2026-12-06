package com.ringguard.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import java.text.DateFormat
import java.util.Date

class RingMonitorService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var audio: AudioManager
    private lateinit var nm: NotificationManager
    private lateinit var settings: RingSettings

    private var lastAlertKey: String? = null   // so it doesn't buzz every 15s

    private val volumeObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) = scheduleCheck()
    }
    private val audioReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { scheduleCheck() }
    }

    // backup in case the observer misses something (samsung...)
    private val periodicCheck = object : Runnable {
        override fun run() {
            check()
            handler.postDelayed(this, 15000)
        }
    }
    private val debounced = Runnable { check() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audio = getSystemService(AUDIO_SERVICE) as AudioManager
        nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        settings = RingSettings(this)
        createChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            settings.monitoring = false
            stopSelf()
            return START_NOT_STICKY
        }

        val n = statusNotification("Starting…")
        if (Build.VERSION.SDK_INT >= 34)
            startForeground(STATUS_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else
            startForeground(STATUS_ID, n)

        if (running) {
            check()  // probably settings changed
            return START_STICKY
        }
        running = true

        contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, volumeObserver)
        val filter = IntentFilter()
        filter.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
        filter.addAction("android.media.VOLUME_CHANGED_ACTION") // hidden api but works everywhere
        filter.addAction(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(audioReceiver, filter, RECEIVER_EXPORTED)
        } else {
            registerReceiver(audioReceiver, filter)
        }
        handler.post(periodicCheck)
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacksAndMessages(null)
        try { contentResolver.unregisterContentObserver(volumeObserver) } catch (_: Exception) {}
        try { unregisterReceiver(audioReceiver) } catch (_: Exception) {}
        nm.cancel(ALERT_ID)
        super.onDestroy()
    }

    private fun scheduleCheck() {
        handler.removeCallbacks(debounced)
        handler.postDelayed(debounced, 300)
    }

    private fun check() {
        val required = settings.requiredStep(audio)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_RING)
        val fixed = ArrayList<String>()

        // silent has to go first or setStreamVolume gets ignored
        if (settings.fixSilent && audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) {
            val prev = audio.ringerMode
            try {
                audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
                if (audio.ringerMode == AudioManager.RINGER_MODE_NORMAL)
                    fixed.add("turned off ${modeName(prev)} mode")
            } catch (e: SecurityException) {
                // DND w/o policy access
                Log.w(TAG, "can't change ringer mode", e)
            }
        }

        val before = audio.getStreamVolume(AudioManager.STREAM_RING)
        if (settings.autoRestore && before < required) {
            try {
                audio.setStreamVolume(AudioManager.STREAM_RING, required, 0)
                val after = audio.getStreamVolume(AudioManager.STREAM_RING)
                if (after > before) fixed += "raised volume ${pct(before, max)} → ${pct(after, max)}"
            } catch (e: SecurityException) {
                Log.w(TAG, "setStreamVolume failed", e)
            }
        }

        if (fixed.isNotEmpty()) {
            settings.correctionCount++
            settings.lastCorrection = fixed.joinToString(", ")
            settings.lastCorrectionAt = System.currentTimeMillis()
            Log.i(TAG, "fixed: " + settings.lastCorrection)
        }

        // re-read, might not have worked
        val vol = audio.getStreamVolume(AudioManager.STREAM_RING)
        val mode = audio.ringerMode
        val problems = mutableListOf<String>()
        when (mode) {
            AudioManager.RINGER_MODE_SILENT -> problems.add("Phone is on Silent")
            AudioManager.RINGER_MODE_VIBRATE -> problems.add("Phone is on Vibrate only")
            else -> if (vol < required) problems.add("Ringtone is at ${pct(vol, max)} (needs ${settings.minPercent}%)")
        }

        if (problems.isEmpty()) {
            lastAlertKey = null
            nm.cancel(ALERT_ID)
            nm.notify(STATUS_ID, statusNotification("Ringtone OK at ${pct(vol, max)}"))
            return
        }
        nm.notify(STATUS_ID, statusNotification(problems.joinToString(". ")))
        showAlert(problems)
    }

    private fun showAlert(problems: List<String>) {
        val key = problems.joinToString("|")
        val text = problems.joinToString(". ") + ". You may not hear incoming calls. Tap to fix."
        val b = Notification.Builder(this, ALERT_CHANNEL)
            .setSmallIcon(R.drawable.ic_bell)
            .setContentTitle("Your ringtone may be too quiet")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_ALARM)
        b.setOnlyAlertOnce(key == lastAlertKey)
        lastAlertKey = key
        nm.notify(ALERT_ID, b.build())
    }

    private fun statusNotification(text: String): Notification {
        val stopIntent = Intent(this, RingMonitorService::class.java).setAction(ACTION_STOP)
        val stop = PendingIntent.getService(this, 1, stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return Notification.Builder(this, STATUS_CHANNEL)
            .setSmallIcon(R.drawable.ic_bell)
            .setContentTitle("RingGuard is watching your ringtone")
            .setContentText(text)
            .setContentIntent(openAppIntent())
            .setOngoing(true).setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
    }

    private fun openAppIntent() = PendingIntent.getActivity(this, 0,
        Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    companion object {
        private const val TAG = "RingGuard"
        const val ACTION_STOP = "com.ringguard.app.STOP"
        private const val STATUS_CHANNEL = "status"
        private const val ALERT_CHANNEL = "alerts"
        private const val STATUS_ID = 1
        private const val ALERT_ID = 2

        @Volatile var running = false
            private set

        fun start(ctx: Context) {
            RingSettings(ctx).monitoring = true
            ctx.startForegroundService(Intent(ctx, RingMonitorService::class.java))
        }

        fun stop(ctx: Context) {
            RingSettings(ctx).monitoring = false
            ctx.stopService(Intent(ctx, RingMonitorService::class.java))
        }

        fun pct(step: Int, max: Int): String {
            if (max == 0) return "0%"
            return "${step * 100 / max}%"
        }

        fun modeName(mode: Int) = when (mode) {
            AudioManager.RINGER_MODE_SILENT -> "Silent"
            AudioManager.RINGER_MODE_VIBRATE -> "Vibrate"
            AudioManager.RINGER_MODE_NORMAL -> "Normal"
            else -> "Silent/Vibrate"
        }

        fun formatTime(ms: Long): String =
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))

        fun createChannels(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            val status = NotificationChannel(STATUS_CHANNEL, "Monitoring status", NotificationManager.IMPORTANCE_LOW)
            status.description = "Shows that RingGuard is running"
            nm.createNotificationChannel(status)

            val alerts = NotificationChannel(ALERT_CHANNEL, "Ringtone too quiet", NotificationManager.IMPORTANCE_HIGH)
            alerts.description = "Alerts when the ringtone is muted or too quiet to hear"
            alerts.enableVibration(true)
            alerts.vibrationPattern = longArrayOf(0, 600, 300, 600, 300, 600) // long buzzes, short ones are easy to miss
            alerts.enableLights(true)
            nm.createNotificationChannel(alerts)
        }
    }
}
