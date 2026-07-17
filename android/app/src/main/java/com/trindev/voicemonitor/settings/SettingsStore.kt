package com.trindev.voicemonitor.settings

import android.content.Context
import android.content.SharedPreferences

/**
 * Tiny SharedPreferences-backed settings store.
 * The only setting is the backend base URL (spec §2), defaulting to the
 * USB/adb-reverse path which needs no Wi-Fi (spec §8).
 */
class SettingsStore(context: Context) {

    companion object {
        const val DEFAULT_BASE_URL = "http://127.0.0.1:8000"
        private const val PREFS_NAME = "voice_monitor_settings"
        private const val KEY_BASE_URL = "base_url"
    }

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * Backend base URL. Trailing '/' is stripped on both write and read so
     * callers can safely append paths like "/v1/command". A blank stored
     * value falls back to [DEFAULT_BASE_URL].
     */
    var baseUrl: String
        get() {
            val stored = prefs.getString(KEY_BASE_URL, null)?.trim()?.trimEnd('/')
            return if (stored.isNullOrBlank()) DEFAULT_BASE_URL else stored
        }
        set(value) {
            prefs.edit().putString(KEY_BASE_URL, value.trim().trimEnd('/')).apply()
        }
}
