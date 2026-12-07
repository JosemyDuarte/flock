package dev.chemi.flock

import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import kotlinx.serialization.KSerializer

/** Applies a change to a screen's state; the shell saves the result. */
typealias Update<S> = ((S) -> S) -> Unit

/**
 * One full-screen page of Flock. Swipe moves between screens, a tap opens the current screen's
 * [Settings] beside its [Content], and a long press opens the app settings.
 *
 * [S] is everything the screen keeps across restarts: its settings and any state that must outlive
 * the page, such as a running timer. It is stored as JSON under "screen.[id]", so it must be
 * `@Serializable`, and its defaults are [defaults]. Change [id] and users lose that state.
 *
 * Add a screen to [SCREENS] to ship it. See AGENTS.md.
 */
abstract class Screen<S : Any>(val id: String, val title: String, val defaults: S, val serializer: KSerializer<S>) {
    /**
     * The page, filling the whole screen. A page leaves composition when swiped away, so anything
     * that must keep running belongs in [S]. [settingsOpen] is true while [Settings] shows beside it.
     */
    @Composable
    abstract fun Content(state: S, update: Update<S>, settingsOpen: Boolean)

    /** The body of the settings panel, below a header the shell draws. Changes apply live. */
    @Composable
    abstract fun Settings(state: S, update: Update<S>)

    /** Where [S] is stored in [flockPrefs]. */
    val key: String get() = "screen.$id"

    fun load(prefs: SharedPreferences): LoadedScreen<S> = LoadedScreen(this, Stored(prefs, key, serializer, defaults))
}

/** A [Screen] with its stored state, so the shell can render a list of mixed screens. */
class LoadedScreen<S : Any>(val screen: Screen<S>, private val stored: Stored<S>) {
    val id get() = screen.id

    @Composable
    fun Content(settingsOpen: Boolean) = screen.Content(stored.value, stored::update, settingsOpen)

    @Composable
    fun Settings() = screen.Settings(stored.value, stored::update)
}
