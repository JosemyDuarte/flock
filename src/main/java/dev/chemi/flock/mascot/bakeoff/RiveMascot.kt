package dev.chemi.flock.mascot.bakeoff

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import app.rive.runtime.kotlin.RiveAnimationView
import app.rive.runtime.kotlin.core.Fit
import app.rive.runtime.kotlin.core.Rive
import dev.chemi.flock.R

/**
 * The mascot as Rive's sample `mascot.riv` (see `res/README-raw.md`), autoplaying its one looping
 * animation at vsync, for the renderer bakeoff. It ignores the mood: it measures the runtime's cost,
 * not a design.
 */
@Composable
fun RiveMascot(modifier: Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { context ->
            Rive.init(context)
            RiveAnimationView(context, null).apply {
                setRiveResource(R.raw.mascot_rive, autoplay = true, fit = Fit.CONTAIN)
            }
        },
    )
}
