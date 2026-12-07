package dev.chemi.flock

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

/** The settings as Compose state, saved as one JSON string in SharedPreferences on every change. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var settings by mutableStateOf(decodeSettings(prefs.getString(KEY, null)))
        private set

    fun update(change: (FlockSettings) -> FlockSettings) {
        settings = change(settings)
        prefs.edit { putString(KEY, encodeSettings(settings)) }
    }

    private companion object {
        const val PREFS_NAME = "flock"
        const val KEY = "settings"
    }
}
