package dev.chemi.flock.mascot

import android.view.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** One reading from the phone's own sensors, already in the screen's frame. */
sealed interface Felt {
    /**
     * The specific force the phone feels along the screen's right ([x]) and up ([y]) axes, and its
     * full [magnitude], in m/s². At rest it is gravity's reaction, pointing up.
     */
    data class Force(val x: Float, val y: Float, val magnitude: Float) : Felt

    /** Ambient light, in lux. */
    data class Light(val lux: Float) : Felt

    /** Whether something is close to the proximity sensor beside the screen. */
    data class Near(val near: Boolean) : Felt
}

/** A short reaction to something sudden, begun at [start] seconds on the face's clock. */
data class Reaction(val kind: Kind, val start: Double) {
    enum class Kind(val seconds: Double) {
        /** A bump, a shake or the lights going out: the eyes go wide and it hops. */
        Startled(1.2),

        /** The lights coming on: it screws its eyes shut, then blinks them open. */
        Dazzled(1.4),

        /** A hand waved over the screen: a happy hop, a big smile and a look up. */
        Greeted(1.6),
    }
}

/**
 * What the mascot has felt from the phone, as of [t] seconds on the face's clock. The body is a
 * jelly on a damped spring: [slosh] is its sideways sway in R and [sloshSpeed] its velocity, both
 * driven by [force], so tilting the phone leans it downhill and a shove makes it wobble.
 * [luxBaseline] is a slow average of log10 lux, against which a sudden change is judged.
 * [darkSince] is when the room went dark, null while it is lit.
 */
data class Body(
    val t: Double = 0.0,
    val force: Felt.Force? = null,
    val slosh: Float = 0f,
    val sloshSpeed: Float = 0f,
    val lux: Float? = null,
    val luxBaseline: Float? = null,
    val darkSince: Double? = null,
    val near: Boolean = false,
    val reactions: List<Reaction> = emptyList(),
)

/** The device-axis force [x], [y], [z] in the frame of a screen turned by [rotation], a `Surface.ROTATION_*`. */
fun screenForce(x: Float, y: Float, z: Float, rotation: Int): Felt.Force {
    val magnitude = sqrt(x * x + y * y + z * z)
    return when (rotation) {
        Surface.ROTATION_90 -> Felt.Force(-y, x, magnitude)
        Surface.ROTATION_180 -> Felt.Force(-x, -y, magnitude)
        Surface.ROTATION_270 -> Felt.Force(y, -x, magnitude)
        else -> Felt.Force(x, y, magnitude)
    }
}

/**
 * The body after feeling [felt] at [now]. A jolt, a sudden change in light, or something coming near
 * starts its reaction, unless one of that kind is still running.
 */
fun Body.feel(felt: Felt, now: Double): Body = when (felt) {
    is Felt.Force -> copy(force = felt).reactIf(abs(felt.magnitude - GRAVITY) > JOLT, Reaction.Kind.Startled, now)

    is Felt.Light -> {
        val level = log10(max(felt.lux, MIN_LUX))
        val change = luxBaseline?.let { level - it } ?: 0f
        val sudden = abs(change) > SUDDEN_LIGHT
        val darkSince = when {
            felt.lux <= DARK_LUX -> darkSince ?: now
            felt.lux > DARK_LUX * 2 -> null
            else -> darkSince
        }
        copy(
            lux = felt.lux,
            luxBaseline = if (sudden || luxBaseline == null) level else luxBaseline + (level - luxBaseline) * 0.1f,
            darkSince = darkSince,
        ).reactIf(sudden, if (change > 0) Reaction.Kind.Dazzled else Reaction.Kind.Startled, now)
    }

    is Felt.Near -> copy(near = felt.near).reactIf(felt.near && !near, Reaction.Kind.Greeted, now)
}

/** The body moved on to [now]: the jelly springs toward where the force pulls it, and finished reactions drop. */
fun Body.step(now: Double): Body {
    val dt = (now - t).coerceIn(0.0, MAX_STEP)
    val target = (force?.let { -it.x / GRAVITY } ?: 0f).coerceIn(-1f, 1f)
    var x = slosh
    var v = sloshSpeed
    val steps = ceil(dt / SUBSTEP).toInt()
    repeat(steps) {
        val h = (dt / steps).toFloat()
        v += (OMEGA * OMEGA * (target - x) - 2 * DAMPING * OMEGA * v) * h
        x += v * h
    }
    return copy(t = now, slosh = x, sloshSpeed = v, reactions = reactions.filter { now - it.start < it.kind.seconds })
}

/**
 * This shape as the mascot feels [body] at [Body.t]. It leans with its slosh and its eyes slide
 * downhill; a dark room dims it and lowers its lids, and after [FALL_ASLEEP] seconds of dark it
 * sleeps; sunlight makes it squint; each running reaction plays over the top. A body that has felt
 * nothing leaves the shape as it is.
 */
fun Shape.feeling(body: Body): Shape {
    val t = body.t
    val dark = body.lux?.let(::darkness) ?: 0f
    val asleep = body.darkSince?.let { dark * smooth(((t - it - FALL_ASLEEP) / 3.0).toFloat()) } ?: 0f
    val lids = (1f - 0.45f * dark - 0.5f * (body.lux?.let(::glare) ?: 0f)) * (1f - asleep)
    var shape = copy(
        color = if (dark > 0f) lerp(color, Color.Black, 0.4f * dark) else color,
        lean = lean + 0.55f * body.slosh,
        gazeX = gazeX + 0.12f * body.slosh,
        eyeOpenLeft = eyeOpenLeft * lids,
        eyeOpenRight = eyeOpenRight * lids,
        smile = mix(smile, 0.2f, asleep),
        sleep = max(sleep, asleep),
    )
    for (reaction in body.reactions) shape = shape.reacting(reaction.kind, t - reaction.start)
    return shape
}

private fun Body.reactIf(sudden: Boolean, kind: Reaction.Kind, now: Double): Body =
    if (sudden && reactions.none { it.kind == kind }) copy(reactions = reactions + Reaction(kind, now)) else this

/** This shape [age] seconds into a [kind] reaction. */
private fun Shape.reacting(kind: Reaction.Kind, age: Double): Shape {
    val e = envelope(age, kind.seconds)
    if (e <= 0f) return this
    val awake = copy(sleep = sleep * (1 - e))
    return when (kind) {
        Reaction.Kind.Startled -> awake.copy(
            eyeOpenLeft = max(eyeOpenLeft, e),
            eyeOpenRight = max(eyeOpenRight, e),
            eyeSizeLeft = eyeSizeLeft * (1 + 0.35f * e),
            eyeSizeRight = eyeSizeRight * (1 + 0.35f * e),
            squeeze = squeeze * (1 - e),
            mouthOpen = mix(mouthOpen, 0.35f, e),
            smile = mix(smile, 0f, e),
            lift = lift + hop(age, 0.35f),
        )

        Reaction.Kind.Dazzled -> awake.copy(
            squeeze = max(squeeze, e),
            eyeOpenLeft = eyeOpenLeft * (1 - 0.6f * e),
            eyeOpenRight = eyeOpenRight * (1 - 0.6f * e),
            smile = mix(smile, -0.3f, e),
        )

        Reaction.Kind.Greeted -> awake.copy(
            eyeOpenLeft = max(eyeOpenLeft, e),
            eyeOpenRight = max(eyeOpenRight, e),
            eyeSizeLeft = eyeSizeLeft * (1 + 0.15f * e),
            eyeSizeRight = eyeSizeRight * (1 + 0.15f * e),
            squeeze = squeeze * (1 - e),
            gazeY = mix(gazeY, -0.08f, e),
            mouthOpen = mouthOpen * (1 - e),
            smile = mix(smile, 1f, e),
            lift = lift + hop(age, 0.22f) + hop(age - 0.45, 0.14f),
        )
    }
}

/** How dark a room of [lux] is: 0 at [LIT_LUX] and above, 1 at [DARK_LUX] and below, even in log. */
private fun darkness(lux: Float): Float =
    ((log10(LIT_LUX) - log10(max(lux, MIN_LUX))) / (log10(LIT_LUX) - log10(DARK_LUX))).coerceIn(0f, 1f)

/** How much sunlight is on the screen: 0 at 10 000 lux and below, 1 at 40 000 and above. */
private fun glare(lux: Float): Float = ((lux - 10_000f) / 30_000f).coerceIn(0f, 1f)

/** 0 to 1 over a reaction of [seconds]: a quick rise, then an eased fall to 0 at the end. */
private fun envelope(age: Double, seconds: Double): Float {
    if (age < 0 || age >= seconds) return 0f
    if (age < ATTACK) return (age / ATTACK).toFloat()
    return smooth(((seconds - age) / (seconds - ATTACK)).toFloat())
}

/** A hop of [height] R that leaves the floor at age 0 and lands [HOP] seconds later. */
private fun hop(age: Double, height: Float): Float = if (age in 0.0..HOP) height * sin(PI * age / HOP).toFloat() else 0f

private fun smooth(k: Float): Float = k.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

private fun mix(a: Float, b: Float, k: Float) = a + (b - a) * k

private const val GRAVITY = 9.81f

/** How far the force may stray from gravity, in m/s², before it counts as a jolt. */
private const val JOLT = 3f

/** A change in light by this much in log10 (about 4x) at once is sudden. */
private const val SUDDEN_LIGHT = 0.6f

private const val MIN_LUX = 0.1f
private const val DARK_LUX = 3f
private const val LIT_LUX = 40f

/** Seconds of dark before the mascot nods off. */
const val FALL_ASLEEP = 45.0

/** The jelly's natural frequency, in rad/s, and its damping ratio: about 1.4 wobbles a second, dying slowly. */
private const val OMEGA = (2 * PI * 1.4).toFloat()
private const val DAMPING = 0.18f
private const val SUBSTEP = 1.0 / 120
private const val MAX_STEP = 0.1

private const val ATTACK = 0.08
private const val HOP = 0.42
