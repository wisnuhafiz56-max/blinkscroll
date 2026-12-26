package com.blinkscroll

import android.content.Context
import android.content.SharedPreferences

class PrefsManager(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var sensitivity: Float
        get() = prefs.getFloat(KEY_SENSITIVITY, DEFAULT_SENSITIVITY)
            .coerceIn(MIN_SENSITIVITY, MAX_SENSITIVITY)
        set(value) {
            prefs.edit()
                .putFloat(KEY_SENSITIVITY, value.coerceIn(MIN_SENSITIVITY, MAX_SENSITIVITY))
                .apply()
        }

    var holdDurationMs: Long
        get() = prefs.getLong(KEY_HOLD_DURATION_MS, DEFAULT_HOLD_DURATION_MS)
            .coerceIn(MIN_HOLD_DURATION_MS, MAX_HOLD_DURATION_MS)
        set(value) {
            prefs.edit()
                .putLong(KEY_HOLD_DURATION_MS, value.coerceIn(MIN_HOLD_DURATION_MS, MAX_HOLD_DURATION_MS))
                .apply()
        }

    var cooldownMs: Long
        get() = prefs.getLong(KEY_COOLDOWN_MS, DEFAULT_COOLDOWN_MS)
            .coerceIn(MIN_COOLDOWN_MS, MAX_COOLDOWN_MS)
        set(value) {
            prefs.edit()
                .putLong(KEY_COOLDOWN_MS, value.coerceIn(MIN_COOLDOWN_MS, MAX_COOLDOWN_MS))
                .apply()
        }

    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        private const val PREFS_NAME = "blinkscroll_prefs"

        const val KEY_SENSITIVITY = "sensitivity"
        const val KEY_HOLD_DURATION_MS = "hold_duration_ms"
        const val KEY_COOLDOWN_MS = "cooldown_ms"

        const val MIN_SENSITIVITY = 0.3f
        const val MAX_SENSITIVITY = 0.8f
        const val DEFAULT_SENSITIVITY = 0.55f

        const val MIN_HOLD_DURATION_MS = 200L
        const val MAX_HOLD_DURATION_MS = 800L
        const val DEFAULT_HOLD_DURATION_MS = 350L

        const val MIN_COOLDOWN_MS = 500L
        const val MAX_COOLDOWN_MS = 3000L
        const val DEFAULT_COOLDOWN_MS = 1500L
    }
}
