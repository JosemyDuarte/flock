package dev.chemi.flock.mascot

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.chemi.flock.mascot.bakeoff.LottieMascot
import dev.chemi.flock.mascot.bakeoff.Renderer
import dev.chemi.flock.mascot.bakeoff.RiveMascot
import dev.chemi.flock.mascot.bakeoff.chosenRenderer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.tan
import kotlinx.coroutines.delay

/**
 * Draws the mascot showing [face], filling [modifier]'s bounds on a black page. The caller owns the
 * background and the burn-in drift; this only draws the creature and its readout.
 *
 * The creature moves at about 30 frames a second while the page is started, and a new mood blends
 * in over [BLEND_SECONDS]. Only the canvas redraws per frame; nothing recomposes.
 */
@Composable
fun MascotFace(face: Face, modifier: Modifier = Modifier) {
    when (remember { chosenRenderer() }) {
        Renderer.Canvas -> CanvasMascot(face, modifier, FRAME_PAUSE_MS)
        Renderer.CanvasVsync -> CanvasMascot(face, modifier, framePauseMs = 0L)
        Renderer.Lottie -> LottieMascot(face, modifier)
        Renderer.Rive -> RiveMascot(modifier)
    }
}

/** The Canvas renderer, pausing [framePauseMs] between frames. */
@Composable
private fun CanvasMascot(face: Face, modifier: Modifier, framePauseMs: Long) {
    val clock = remember { mutableDoubleStateOf(0.0) }
    var layers by remember { mutableStateOf(listOf(Layer(face.mood, Double.NEGATIVE_INFINITY))) }
    LaunchedEffect(face.mood) { layers = layers.then(face.mood, clock.doubleValue) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        var origin = -1L
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                withFrameNanos { nanos ->
                    if (origin < 0) origin = nanos
                    clock.doubleValue = (nanos - origin) / 1e9
                }
                delay(framePauseMs)
            }
        }
    }
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) { drawMascot(look(layers, clock.doubleValue)) }
        readoutText(face)?.let { text ->
            Text(
                text,
                color = face.mood.pose.color,
                fontSize = 24.sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .fillMaxHeight(1 - FLOOR)
                    .wrapContentHeight(Alignment.CenterVertically),
            )
        }
    }
}

/** Sleep between frames; the wait for the next vsync after it makes a frame about every 33 ms. */
private const val FRAME_PAUSE_MS = 24L

/** The floor line, as a fraction of the height from the top. Below it is room for the readout. */
private const val FLOOR = 0.84f

private val INK = Color.Black

/**
 * Draws [shape] standing on the floor line, centered, its body radius sized to the bounds. Tilt
 * bends the body over its flat foot and turns the face with it, so the blob never leaves the floor.
 */
internal fun DrawScope.drawMascot(shape: Shape) {
    val r = min(size.height * 0.25f, size.width * 0.16f)
    translate(size.width / 2 + shape.dx * r, size.height * FLOOR) {
        val floor = floorHalfWidth(shape) * r
        drawOval(shape.color.copy(alpha = 0.22f), Offset(-floor, -0.035f * r), Size(2 * floor, 0.07f * r))
        val body = bodyPath(shape, r)
        drawPath(body, shape.color)
        clipPath(body) {
            rotate(shape.tilt, pivot = faceCenter(shape, r)) { drawFace(shape, r) }
        }
        drawSweat(shape, r)
        drawSteam(shape, r)
        drawSleep(shape, r)
    }
}

private fun floorHalfWidth(shape: Shape) = shape.width * (1 + shape.spread) + 0.08f

/**
 * The body outline, foot at the origin, y up the screen as negative: a superellipse with a rounded
 * top and a flat bottom, flared at the floor by [Shape.spread] and hung sideways by [hang].
 */
private fun bodyPath(shape: Shape, r: Float): Path = Path().apply {
    for (i in 0 until BODY_POINTS) {
        val angle = 2 * PI * i / BODY_POINTS
        val u = cos(angle).toFloat()
        val v = sin(angle).toFloat()
        val exponent = if (v < 0) 2f / 2.3f else 2f / 5f
        val up = 0.5f - 0.5f * sign(v) * abs(v).pow(exponent)
        val x = shape.width * sign(u) * abs(u).pow(exponent) * (1 + shape.spread * (1 - up).pow(2)) +
            hang(shape, up)
        val point = Offset(x * r, -up * shape.height * r)
        if (i == 0) moveTo(point.x, point.y) else lineTo(point.x, point.y)
    }
    close()
}

private const val BODY_POINTS = 72

/** How far the body at height fraction [up] hangs sideways, in R: its lean plus its tilt. */
private fun hang(shape: Shape, up: Float): Float =
    shape.lean * up * up + tan(Math.toRadians(shape.tilt.toDouble())).toFloat() * shape.height * up

/** Where the face sits: its center, in px from the foot. */
private fun faceCenter(shape: Shape, r: Float): Offset {
    val up = 0.6f
    return Offset(hang(shape, up) * r, -up * shape.height * r)
}

private fun DrawScope.drawFace(shape: Shape, r: Float) {
    val face = faceCenter(shape, r)
    val gaze = Offset(shape.gazeX * r, shape.gazeY * r)
    val spacing = 0.36f * r * (0.6f + 0.4f * shape.width)
    val eyes = face + gaze + Offset(0f, -0.06f * r)
    drawEye(shape, eyes + Offset(-spacing, 0f), shape.eyeSizeLeft * r, shape.eyeOpenLeft, side = -1f, r)
    drawEye(shape, eyes + Offset(spacing, 0f), shape.eyeSizeRight * r, shape.eyeOpenRight, side = 1f, r)
    drawMouth(shape, face + gaze * 0.5f + Offset(0f, 0.3f * r), r)
}

private fun DrawScope.drawEye(shape: Shape, center: Offset, radius: Float, open: Float, side: Float, r: Float) {
    val line = Stroke(width = 0.065f * r, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when {
        shape.squeeze > 0.5f -> drawPath(
            Path().apply {
                moveTo(center.x + side * radius, center.y - radius * 0.8f)
                lineTo(center.x - side * radius * 0.8f, center.y)
                lineTo(center.x + side * radius, center.y + radius * 0.8f)
            },
            INK,
            style = line,
        )

        open < CLOSED -> drawPath(
            Path().apply {
                moveTo(center.x - radius, center.y)
                quadraticTo(center.x, center.y + radius * 0.9f, center.x + radius, center.y)
            },
            INK,
            style = line,
        )

        else -> {
            drawCircle(INK, radius, center)
            val lidEdge = center.y - radius + 2 * radius * (1 - open)
            rotate(side * shape.lidSlant, pivot = Offset(center.x, lidEdge)) {
                drawRect(
                    shape.color,
                    topLeft = Offset(center.x - 2 * radius, lidEdge - 3 * radius),
                    size = Size(4 * radius, 3 * radius),
                )
            }
        }
    }
}

private fun DrawScope.drawMouth(shape: Shape, center: Offset, r: Float) {
    if (shape.mouthOpen > 0.04f) {
        val half = Size((0.09f + 0.11f * shape.mouthOpen) * r, 0.2f * shape.mouthOpen * r)
        drawOval(INK, topLeft = center - Offset(half.width, half.height), size = half * 2f)
        return
    }
    val halfWidth = 0.17f * r
    val mouth = Path()
    for (i in 0..MOUTH_POINTS) {
        val x = -1f + 2f * i / MOUTH_POINTS
        val zigzag = if (i % 2 == 0) -1f else 1f
        val y = shape.smile * 0.14f * (1 - x * x) + shape.wave * 0.045f * zigzag
        val point = center + Offset(x * halfWidth, y * r)
        if (i == 0) mouth.moveTo(point.x, point.y) else mouth.lineTo(point.x, point.y)
    }
    drawPath(mouth, INK, style = Stroke(0.06f * r, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private const val MOUTH_POINTS = 8

/** Two drops running down either side of the head, out of step. */
private fun DrawScope.drawSweat(shape: Shape, r: Float) {
    if (shape.sweat <= 0f) return
    for ((side, offset) in listOf(1f to 0f, -1f to 0.5f)) {
        val p = (shape.sweatPhase + offset) % 1f
        val up = 0.82f - 0.35f * p
        val x = side * (shape.width * 1.02f + 0.2f) + hang(shape, up)
        val tip = Offset(x * r, -up * shape.height * r)
        val drop = 0.1f * r
        val path = Path().apply {
            moveTo(tip.x, tip.y - drop * 1.6f)
            quadraticTo(tip.x + drop * 1.1f, tip.y + drop * 0.2f, tip.x, tip.y + drop)
            quadraticTo(tip.x - drop * 1.1f, tip.y + drop * 0.2f, tip.x, tip.y - drop * 1.6f)
        }
        drawPath(path, shape.color.copy(alpha = shape.sweat * fade(p)))
    }
}

/** Three wavy heat lines rising off the top of the head. */
private fun DrawScope.drawSteam(shape: Shape, r: Float) {
    if (shape.steam <= 0f) return
    val top = Offset(hang(shape, 1f) * r, -shape.height * r)
    for (i in -1..1) {
        val p = (shape.steamPhase + 0.33f * (i + 1)) % 1f
        val base = top + Offset(i * 0.34f * r, -(0.12f + 0.22f * p) * r)
        val path = Path()
        for (j in 0..STEAM_POINTS) {
            val s = j / STEAM_POINTS.toFloat()
            val point = base + Offset(0.06f * r * sin(2 * PI * (s * 1.5 + p)).toFloat(), -0.32f * s * r)
            if (j == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
        }
        drawPath(
            path,
            shape.color.copy(alpha = shape.steam * fade(p)),
            style = Stroke(0.065f * r, cap = StrokeCap.Round),
        )
    }
}

private const val STEAM_POINTS = 12

/** Three z's drifting up and away from the top of the head, growing as they go. */
private fun DrawScope.drawSleep(shape: Shape, r: Float) {
    if (shape.sleep <= 0f) return
    val top = Offset((shape.width * 0.6f + hang(shape, 1f)) * r, -shape.height * r)
    for (i in 0..2) {
        val p = (shape.sleepPhase + i / 3f) % 1f
        val center = top + Offset((0.1f + 0.9f * p) * r, -(0.05f + 0.6f * p) * r)
        val half = (0.06f + 0.1f * p) * r
        val z = Path().apply {
            moveTo(center.x - half, center.y - half)
            lineTo(center.x + half, center.y - half)
            lineTo(center.x - half, center.y + half)
            lineTo(center.x + half, center.y + half)
        }
        drawPath(
            z,
            shape.color.copy(alpha = shape.sleep * fade(p)),
            style = Stroke(0.045f * r, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}

/** 0 at the ends of a cycle, 1 through its middle. */
private fun fade(p: Float): Float = min(1f, max(0f, sin(PI * p).toFloat() * 1.6f))
