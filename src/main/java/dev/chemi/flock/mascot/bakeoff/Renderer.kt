package dev.chemi.flock.mascot.bakeoff

import android.util.Log
import dev.chemi.flock.BuildConfig

/**
 * Which renderer draws the mascot, for the renderer bakeoff. Debug builds read it from the system
 * property `debug.flock.mascot` each time the page enters composition:
 *
 *     adb shell setprop debug.flock.mascot canvas-vsync
 *
 * then swipe away from the Mascot page and back. Unset, unknown, or a release build: [Canvas].
 */
enum class Renderer(val prop: String) {
    /** The shipped renderer, about 30 frames a second. */
    Canvas("canvas"),

    /** The same drawing redrawn on every vsync, to compare per-frame cost with the libraries. */
    CanvasVsync("canvas-vsync"),

    /** A generated Lottie blob (res/raw/mascot_blob.json), at vsync. */
    Lottie("lottie"),

    /** Rive's sample character (res/raw/mascot_rive.riv), at vsync. */
    Rive("rive"),
}

/** The renderer chosen by `debug.flock.mascot`; logged under the tag `flock.mascot`. */
fun chosenRenderer(): Renderer {
    if (!BuildConfig.DEBUG) return Renderer.Canvas
    val value = runCatching {
        ProcessBuilder("getprop", PROP).start().inputStream.bufferedReader().use { it.readText().trim() }
    }.getOrDefault("")
    val renderer = Renderer.entries.firstOrNull { it.prop == value } ?: Renderer.Canvas
    Log.i("flock.mascot", "renderer=${renderer.prop} ($PROP='$value')")
    return renderer
}

private const val PROP = "debug.flock.mascot"
