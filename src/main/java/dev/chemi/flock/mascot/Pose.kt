package dev.chemi.flock.mascot

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import java.util.Locale
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * How the mascot holds itself in one mood, and how it moves while the mood lasts. The blob sits on
 * the floor; lengths are in body radii (R), angles in degrees, periods in seconds, amounts 0 to 1.
 * The defaults are a neutral, still blob: each mood in [pose] names only what it changes.
 */
data class Pose(
    val color: Color,
    /** Half the body's width. */
    val width: Float = 1f,
    /** The body's height above the floor. */
    val height: Float = 1.9f,
    /** Extra width at the floor, as a fraction of [width]: a puddle or a melt. */
    val spread: Float = 0f,
    /** How far the top hangs sideways: a slump or a wilt. */
    val lean: Float = 0f,
    /** Rotation of the whole body about its foot. */
    val tilt: Float = 0f,
    /** 1 is a round eye; less drops the lid over it; below [CLOSED] the eye is drawn shut. */
    val eyeOpen: Float = 1f,
    val eyeSize: Float = 0.15f,
    /** Lid angle: positive droops the outer corners (tired, sad). */
    val lidSlant: Float = 0f,
    /** Above 0.5 the eyes are squeezed shut as > <. */
    val squeeze: Float = 0f,
    /** How far the gaze sits below center. */
    val gazeY: Float = 0f,
    /** 0 is a closed mouth, 1 a wide O. */
    val mouthOpen: Float = 0f,
    /** -1 frowns, 1 smiles; for a closed mouth. */
    val smile: Float = 0f,
    /** A zigzag closed mouth: chattering or unsure. */
    val wave: Float = 0f,
    val breathPeriod: Float = 5f,
    /** Breathing stretch, as a fraction of [height]. */
    val breathAmp: Float = 0.02f,
    /** How much the mouth opens and shuts with each breath. */
    val gulp: Float = 0f,
    /** Fast sideways tremble, in R. */
    val shiver: Float = 0f,
    /** Slow rocking about the foot, in degrees. */
    val sway: Float = 0f,
    val swayPeriod: Float = 7f,
    /** Slow gaze wander, in R. */
    val lookAround: Float = 0f,
    /** Eyes of mismatched size that slowly swap. */
    val eyeSwap: Float = 0f,
    /** Seconds between blinks; 0 never blinks. */
    val blinkEvery: Float = 0f,
    val sweat: Float = 0f,
    val steam: Float = 0f,
    val sleep: Float = 0f,
)

/**
 * Each mood's pose and accent color. Colors are flat, distinct in hue, and bright enough to read on
 * black: Content green 0xFF4CE08A, Stuffy yellow 0xFFF2D04B, Drowsy violet 0xFF9B87FF, Gasping
 * magenta 0xFFFF5FC4, Cold ice blue 0xFF4FC3FF, Hot red-orange 0xFFFF6A3D, Confused cream
 * 0xFFEDE3CC, Lost dim grey 0xFF6E6E78.
 */
val Mood.pose: Pose
    get() = when (this) {
        Mood.Content -> Pose(
            color = Color(0xFF4CE08A),
            spread = 0.04f,
            smile = 0.7f,
            breathPeriod = 5f,
            breathAmp = 0.025f,
            blinkEvery = 6f,
        )

        Mood.Stuffy -> Pose(
            color = Color(0xFFF2D04B),
            width = 1.08f,
            height = 1.62f,
            spread = 0.12f,
            lean = 0.18f,
            eyeOpen = 0.5f,
            lidSlant = 8f,
            gazeY = 0.04f,
            smile = -0.35f,
            breathPeriod = 4.5f,
            breathAmp = 0.025f,
            blinkEvery = 7f,
        )

        Mood.Drowsy -> Pose(
            color = Color(0xFF9B87FF),
            width = 1.22f,
            height = 1.3f,
            spread = 0.38f,
            eyeOpen = 0.2f,
            lidSlant = 12f,
            gazeY = 0.06f,
            mouthOpen = 0.12f,
            breathPeriod = 6f,
            breathAmp = 0.035f,
            sway = 7f,
            swayPeriod = 8f,
        )

        Mood.Gasping -> Pose(
            color = Color(0xFFFF5FC4),
            width = 1.5f,
            height = 0.95f,
            spread = 0.22f,
            eyeSize = 0.17f,
            lidSlant = -14f,
            mouthOpen = 1f,
            breathPeriod = 1.3f,
            breathAmp = 0.08f,
            gulp = 0.7f,
        )

        Mood.Cold -> Pose(
            color = Color(0xFF4FC3FF),
            width = 0.78f,
            height = 1.35f,
            squeeze = 1f,
            wave = 1f,
            breathPeriod = 3f,
            breathAmp = 0.015f,
            shiver = 0.04f,
        )

        Mood.Hot -> Pose(
            color = Color(0xFFFF6A3D),
            width = 0.8f,
            height = 2.25f,
            spread = 0.18f,
            lean = 0.4f,
            eyeOpen = 0.45f,
            lidSlant = 14f,
            mouthOpen = 0.5f,
            breathPeriod = 0.9f,
            breathAmp = 0.025f,
            gulp = 0.5f,
            sweat = 1f,
            steam = 1f,
        )

        Mood.Confused -> Pose(
            color = Color(0xFFEDE3CC),
            tilt = -18f,
            wave = 0.6f,
            sway = 4f,
            swayPeriod = 6f,
            lookAround = 0.14f,
            eyeSwap = 1f,
            blinkEvery = 4f,
        )

        Mood.Lost -> Pose(
            color = Color(0xFF6E6E78),
            width = 1.12f,
            height = 1.45f,
            spread = 0.14f,
            eyeOpen = 0f,
            smile = 0.25f,
            breathPeriod = 6.5f,
            breathAmp = 0.04f,
            sleep = 1f,
        )
    }

/** Below this openness an eye is drawn shut. */
const val CLOSED = 0.12f

/**
 * The mascot as drawn in one frame: a [Pose] with its motion applied at a moment. Units are as in
 * [Pose]; [dx] is a sideways offset in R and [lift] a height above the floor in R, for a hop. The
 * `*Phase` fields run 0 to 1 through one cycle of a drip, a puff of steam or a rising z.
 */
data class Shape(
    val color: Color,
    val width: Float,
    val height: Float,
    val spread: Float,
    val lean: Float,
    val tilt: Float,
    val dx: Float,
    val eyeOpenLeft: Float,
    val eyeOpenRight: Float,
    val eyeSizeLeft: Float,
    val eyeSizeRight: Float,
    val lidSlant: Float,
    val squeeze: Float,
    val gazeX: Float,
    val gazeY: Float,
    val mouthOpen: Float,
    val smile: Float,
    val wave: Float,
    val sweat: Float,
    val sweatPhase: Float,
    val steam: Float,
    val steamPhase: Float,
    val sleep: Float,
    val sleepPhase: Float,
    val lift: Float = 0f,
)

/** [pose] in motion at [t] seconds. Every motion is periodic in [t]. */
fun shapeAt(pose: Pose, t: Double): Shape {
    val breath = wave(t, pose.breathPeriod)
    val blink = blink(t, pose.blinkEvery)
    val swap = pose.eyeSwap * 0.45f * wave(t, 5f)
    val open = pose.eyeOpen * blink
    return Shape(
        color = pose.color,
        width = pose.width * (1f - pose.breathAmp * 0.5f * breath),
        height = pose.height * (1f + pose.breathAmp * breath),
        spread = pose.spread,
        lean = pose.lean,
        tilt = pose.tilt + pose.sway * wave(t, pose.swayPeriod),
        dx = pose.shiver * (0.6f * wave(t, 1 / 7.3f) + 0.4f * wave(t, 1 / 11.1f)),
        eyeOpenLeft = open,
        eyeOpenRight = open,
        eyeSizeLeft = pose.eyeSize * (1f + swap),
        eyeSizeRight = pose.eyeSize * (1f - swap),
        lidSlant = pose.lidSlant,
        squeeze = pose.squeeze,
        gazeX = pose.lookAround * wave(t, 7f),
        gazeY = pose.gazeY + pose.lookAround * 0.4f * wave(t, 4.9f),
        mouthOpen = pose.mouthOpen * (1f - pose.gulp * (0.5f - 0.5f * breath)),
        smile = pose.smile,
        wave = pose.wave,
        sweat = pose.sweat,
        sweatPhase = phase(t, 1.8f),
        steam = pose.steam,
        steamPhase = phase(t, 2.6f),
        sleep = pose.sleep,
        sleepPhase = phase(t, 4f),
    )
}

/** [from] moved [k] of the way to [to]. */
fun blend(from: Shape, to: Shape, k: Float): Shape {
    if (k <= 0f) return from
    if (k >= 1f) return to
    fun mix(a: Float, b: Float) = a + (b - a) * k
    return Shape(
        color = lerp(from.color, to.color, k),
        width = mix(from.width, to.width),
        height = mix(from.height, to.height),
        spread = mix(from.spread, to.spread),
        lean = mix(from.lean, to.lean),
        tilt = mix(from.tilt, to.tilt),
        dx = mix(from.dx, to.dx),
        eyeOpenLeft = mix(from.eyeOpenLeft, to.eyeOpenLeft),
        eyeOpenRight = mix(from.eyeOpenRight, to.eyeOpenRight),
        eyeSizeLeft = mix(from.eyeSizeLeft, to.eyeSizeLeft),
        eyeSizeRight = mix(from.eyeSizeRight, to.eyeSizeRight),
        lidSlant = mix(from.lidSlant, to.lidSlant),
        squeeze = mix(from.squeeze, to.squeeze),
        gazeX = mix(from.gazeX, to.gazeX),
        gazeY = mix(from.gazeY, to.gazeY),
        mouthOpen = mix(from.mouthOpen, to.mouthOpen),
        smile = mix(from.smile, to.smile),
        wave = mix(from.wave, to.wave),
        sweat = mix(from.sweat, to.sweat),
        sweatPhase = to.sweatPhase,
        steam = mix(from.steam, to.steam),
        steamPhase = to.steamPhase,
        sleep = mix(from.sleep, to.sleep),
        sleepPhase = to.sleepPhase,
        lift = mix(from.lift, to.lift),
    )
}

/** [mood] took over at [start] seconds, blending in from the layers before it. */
data class Layer(val mood: Mood, val start: Double)

/** Seconds a new mood takes to blend in. */
const val BLEND_SECONDS = 0.75

/**
 * The layers after [mood] arrives at [now]: a new layer on top, and the ones already hidden by a
 * finished blend dropped. A mood already on top changes nothing.
 */
fun List<Layer>.then(mood: Mood, now: Double): List<Layer> {
    if (last().mood == mood) return this
    val next = this + Layer(mood, now)
    val covered = next.indexOfLast { now - it.start >= BLEND_SECONDS }
    return if (covered > 0) next.drop(covered) else next
}

/**
 * The mascot at [t] seconds: each layer blends over the ones below, eased over [BLEND_SECONDS], and
 * the body squashes and rebounds as each mood arrives, so a change reads as the creature reacting.
 */
fun look(layers: List<Layer>, t: Double): Shape {
    val shape = layers.drop(1).fold(shapeAt(layers.first().mood.pose, t)) { below, layer ->
        val k = ((t - layer.start) / BLEND_SECONDS).coerceIn(0.0, 1.0).toFloat()
        blend(below, shapeAt(layer.mood.pose, t), k * k * (3 - 2 * k))
    }
    val bounce = layers.sumOf { bounce(t - it.start).toDouble() }.toFloat()
    return shape.copy(height = shape.height * (1 + bounce), width = shape.width * (1 - bounce / 2))
}

/**
 * The small number shown while a band mood holds: ppm for the air moods, °C for the thermal ones,
 * null for the rest or when [Face.readout] is missing.
 */
fun readoutText(face: Face): String? {
    val value = face.readout ?: return null
    return when (face.mood) {
        Mood.Stuffy, Mood.Drowsy, Mood.Gasping -> String.format(Locale.ROOT, "%d ppm", Math.round(value))
        Mood.Cold, Mood.Hot -> String.format(Locale.ROOT, "%.1f °C", value)
        Mood.Content, Mood.Confused, Mood.Lost -> null
    }
}

/**
 * The squash and rebound of a mood that arrived [age] seconds ago, as a change in height. It is over
 * by the time the blend is, so dropping a finished layer never jolts the body.
 */
private fun bounce(age: Double): Float {
    if (age !in 0.0..BLEND_SECONDS) return 0f
    return (-0.14 * sin(2 * PI * age / 0.45) * exp(-age / 0.3) * (1 - age / BLEND_SECONDS)).toFloat()
}

/** sin through one [period] of [t], in -1..1. */
private fun wave(t: Double, period: Float): Float = sin(2 * PI * phase(t, period)).toFloat()

/** Where [t] is in its [period], 0 until 1. */
private fun phase(t: Double, period: Float): Float = ((t / period).mod(1.0)).toFloat()

/** Eye openness factor: 1, dipping to 0 for a 0.18 s blink at the end of every [every] seconds. */
private fun blink(t: Double, every: Float): Float {
    if (every <= 0f) return 1f
    val into = t.mod(every.toDouble()) - (every - BLINK)
    return if (into > 0) (1 - sin(PI * into / BLINK)).toFloat() else 1f
}

private const val BLINK = 0.18
