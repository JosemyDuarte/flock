package dev.chemi.flock

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/**
 * One value as Compose state, saved as a JSON string under [key] on every change. A missing,
 * malformed or invalid stored value (one whose `init` throws) reads as [default].
 */
class Stored<T>(
    private val prefs: SharedPreferences,
    private val key: String,
    private val serializer: KSerializer<T>,
    default: T,
) {
    var value by mutableStateOf(decode(prefs.getString(key, null), serializer, default))
        private set

    fun update(change: (T) -> T) {
        value = change(value)
        prefs.edit { putString(key, encode(value, serializer)) }
    }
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
