package com.ringguard.app

import android.content.Context
import android.media.AudioManager
import kotlin.math.ceil

class RingSettings(ctx: Context) {
    private val prefs = ctx.applicationContext.getSharedPreferences("ringguard", Context.MODE_PRIVATE)

    var monitoring: Boolean
        get() = prefs.getBoolean("monitoring", false)
        set(v) = prefs.edit().putBoolean("monitoring", v).apply()

    // percent of max
    var minPercent: Int
        get() = prefs.getInt("min_percent", 85)
        set(v) {
            prefs.edit().putInt("min_percent", v.coerceIn(MIN_ALLOWED_PERCENT, 100)).apply()
        }

    var autoRestore get() = prefs.getBoolean("auto_restore", true)
        set(v) = prefs.edit().putBoolean("auto_restore", v).apply()
    var fixSilent get() = prefs.getBoolean("fix_silent", true)
        set(v) = prefs.edit().putBoolean("fix_silent", v).apply()

    // history stuff
    var correctionCount: Int
        get() = prefs.getInt("corrections", 0)
        set(v) = prefs.edit().putInt("corrections", v).apply()
    var lastCorrection: String?
        get() = prefs.getString("last_correction", null)
        set(v) = prefs.edit().putString("last_correction", v).apply()
    var lastCorrectionAt: Long
        get() = prefs.getLong("last_correction_at", 0)
        set(v) = prefs.edit().putLong("last_correction_at", v).apply()

    fun requiredStep(am: AudioManager): Int {
        val max = am.getStreamMaxVolume(AudioManager.STREAM_RING)
        // never 0, that's just silent
        return ceil(max * minPercent / 100.0).toInt().coerceIn(1, max)
    }

    companion object {
        const val MIN_ALLOWED_PERCENT = 10
    }
}
