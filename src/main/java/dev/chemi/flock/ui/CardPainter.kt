package dev.chemi.flock.ui

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.graphics.withScale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos

/**
 * Paints one split-flap card centred on the canvas origin: a top and a bottom half split by a
 * hinge, each a tinted panel with its half of the digits. Paints are reused, so a frame does not
 * allocate.
 */
internal class CardPainter(glowRadius: Float) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        maskFilter = BlurMaskFilter(glowRadius, BlurMaskFilter.Blur.NORMAL)
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        fontFeatureSettings = "tnum"
    }

    /** Shows [from] turning into [to] as [progress] runs from 0 to 1, the way [animation] says. */
    fun draw(
        canvas: Canvas,
        cw: Float,
        ch: Float,
        from: String,
        to: String,
        progress: Float,
        animation: DigitAnimation,
        color: Int,
        background: Int,
        glowBoost: Float,
    ) {
        val r = cw * CARD_RADIUS
        paint(glow, color, GLOW_ALPHA * glowBoost)
        canvas.drawRoundRect(-cw / 2f, -ch / 2f, cw / 2f, ch / 2f, r, r, glow)
        text.textSize = ch * DIGIT_SIZE
        val p = if (from == to) 1f else progress.coerceIn(0f, 1f)

        when (if (p >= 1f) DigitAnimation.NONE else animation) {
            DigitAnimation.NONE -> bothHalves(canvas, cw, ch) {
                panel(this, cw, ch, color, background, 1f)
                digits(this, to, 0f, color, 1f)
            }

            // The old top folds down over the hinge, then the new bottom unfolds below it.
            DigitAnimation.FLIP -> {
                val fold = cos(p * PI.toFloat())
                val shade = FLAP_SHADE + (1f - FLAP_SHADE) * abs(fold)
                half(canvas, cw, ch, top = true) {
                    panel(this, cw, ch, color, background, 1f)
                    digits(this, to, 0f, color, 1f)
                }
                half(canvas, cw, ch, top = false) {
                    panel(this, cw, ch, color, background, 1f)
                    digits(this, from, 0f, color, 1f)
                }
                if (fold > 0f) {
                    half(canvas, cw, ch, top = true, scaleY = fold) {
                        panel(this, cw, ch, color, background, shade)
                        digits(this, from, 0f, color, shade)
                    }
                } else {
                    half(canvas, cw, ch, top = false, scaleY = -fold) {
                        panel(this, cw, ch, color, background, shade)
                        digits(this, to, 0f, color, shade)
                    }
                }
            }

            DigitAnimation.SLIDE -> {
                val t = 1f - (1f - p) * (1f - p) * (1f - p)
                bothHalves(canvas, cw, ch) {
                    panel(this, cw, ch, color, background, 1f)
                    digits(this, from, -t * ch, color, 1f)
                    digits(this, to, (1f - t) * ch, color, 1f)
                }
            }

            DigitAnimation.FADE -> {
                val t = p * p * (3f - 2f * p)
                bothHalves(canvas, cw, ch) {
                    panel(this, cw, ch, color, background, 1f)
                    digits(this, from, 0f, color, 1f - t)
                    digits(this, to, 0f, color, t)
                }
            }
        }
    }

    /** Runs [body] clipped to the top or bottom half, squashed toward the hinge by [scaleY]. */
    private inline fun half(
        canvas: Canvas,
        cw: Float,
        ch: Float,
        top: Boolean,
        scaleY: Float = 1f,
        body: Canvas.() -> Unit,
    ) {
        val gap = ch * HINGE_GAP / 2f
        canvas.withScale(1f, scaleY) {
            if (top) clipRect(-cw / 2f, -ch / 2f, cw / 2f, -gap) else clipRect(-cw / 2f, gap, cw / 2f, ch / 2f)
            body()
        }
    }

    private inline fun bothHalves(canvas: Canvas, cw: Float, ch: Float, body: Canvas.() -> Unit) {
        half(canvas, cw, ch, top = true, body = body)
        half(canvas, cw, ch, top = false, body = body)
    }

    /** Opaque, so a folding flap hides the digits behind it. */
    private fun panel(canvas: Canvas, cw: Float, ch: Float, color: Int, background: Int, shade: Float) {
        val r = cw * CARD_RADIUS
        paint(fill, background, 1f)
        canvas.drawRoundRect(-cw / 2f, -ch / 2f, cw / 2f, ch / 2f, r, r, fill)
        paint(fill, color, CARD_ALPHA * shade)
        canvas.drawRoundRect(-cw / 2f, -ch / 2f, cw / 2f, ch / 2f, r, r, fill)
    }

    private fun digits(canvas: Canvas, label: String, dy: Float, color: Int, alpha: Float) {
        if (alpha <= 0f) return
        paint(text, color, alpha)
        canvas.drawText(label, 0f, dy - (text.ascent() + text.descent()) / 2f, text)
    }

    private fun paint(p: Paint, color: Int, alpha: Float) {
        p.color = color
        p.alpha = (alpha.coerceIn(0f, 1f) * 255f).toInt()
    }

    private companion object {
        const val CARD_RADIUS = 0.08f
        const val CARD_ALPHA = 0.18f
        const val GLOW_ALPHA = 0.08f
        const val HINGE_GAP = 0.025f
        const val DIGIT_SIZE = 0.62f
        const val FLAP_SHADE = 0.6f
    }
}
