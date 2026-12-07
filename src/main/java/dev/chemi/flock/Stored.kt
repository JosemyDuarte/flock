package dev.chemi.flock

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/** The one preferences file Flock keeps everything in. */
fun flockPrefs(context: Context): SharedPreferences = context.getSharedPreferences("flock", Context.MODE_PRIVATE)

/**
 * One value as Compose state, saved as a JSON string under [key] on every change. A missing,
 * malformed or invalid stored value (one whose `init` throws) reads as [default]. A write to [key]
 * from elsewhere, such as a notification action, shows up in [value] too.
 */
class Stored<T>(
    private val prefs: SharedPreferences,
    private val key: String,
    private val serializer: KSerializer<T>,
    private val default: T,
) {
    var value by mutableStateOf(read())
        private set

    // SharedPreferences holds its listeners weakly, so this one lives as long as the Stored does.
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, changed ->
        if (changed == key || changed == null) value = read()
    }

    init {
        prefs.registerOnSharedPreferenceChangeListener(listener)
    }

    fun update(change: (T) -> T) {
        value = change(value)
        prefs.edit { putString(key, encode(value, serializer)) }
    }

    private fun read(): T = decode(prefs.getString(key, null), serializer, default)
}

fun <T> decode(raw: String?, serializer: KSerializer<T>, default: T): T {
    if (raw == null) return default
    return try {
        json.decodeFromString(serializer, raw)
    } catch (e: IllegalArgumentException) {
        default
    }
}

fun <T> encode(value: T, serializer: KSerializer<T>): String = json.encodeToString(serializer, value)

private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}
