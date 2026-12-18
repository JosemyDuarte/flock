package dev.chemi.flock.mascot

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Instant
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Golden screenshots of [MascotFace] in every mood, on a 2340 x 1080 landscape phone at 420 dpi,
 * two seconds into its animation clock. Verified on every unit test run; re-record with
 * `./gradlew recordRoborazziDebug`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [35], qualifiers = "w891dp-h411dp-land-420dpi")
class MascotScreenshotTest {

    @get:Rule
    val compose = createComposeRule()

    @Test fun content() = capture(Face(Mood.Content, SINCE))

    @Test fun stuffy() = capture(Face(Mood.Stuffy, SINCE))

    @Test fun drowsy() = capture(Face(Mood.Drowsy, SINCE))

    @Test fun gasping() = capture(Face(Mood.Gasping, SINCE))

    @Test fun cold() = capture(Face(Mood.Cold, SINCE))

    @Test fun hot() = capture(Face(Mood.Hot, SINCE))

    @Test fun confused() = capture(Face(Mood.Confused, SINCE))

    @Test fun lost() = capture(Face(Mood.Lost, SINCE))

    @Test fun stuffyReadout() = capture(Face(Mood.Stuffy, SINCE, 874.0))

    @Test fun drowsyReadout() = capture(Face(Mood.Drowsy, SINCE, 1186.0))

    @Test fun gaspingReadout() = capture(Face(Mood.Gasping, SINCE, 1523.0))

    @Test fun coldReadout() = capture(Face(Mood.Cold, SINCE, 18.4))

    @Test fun hotReadout() = capture(Face(Mood.Hot, SINCE, 27.6))

    /** Content turning to Gasping, halfway through the blend. */
    @Test
    fun contentToGaspingMidway() {
        var face by mutableStateOf(Face(Mood.Content, SINCE))
        compose.mainClock.autoAdvance = false
        compose.setContent { Page(face) }
        compose.mainClock.advanceTimeBy(2000)
        face = Face(Mood.Gasping, SINCE)
        compose.mainClock.advanceTimeBy(380)
        compose.onRoot().captureRoboImage()
    }

    private fun capture(face: Face) {
        compose.mainClock.autoAdvance = false
        compose.setContent { Page(face) }
        compose.mainClock.advanceTimeBy(2000)
        compose.onRoot().captureRoboImage()
    }

    @androidx.compose.runtime.Composable
    private fun Page(face: Face) = MascotFace(face, Modifier.fillMaxSize().background(Color.Black))

    private companion object {
        val SINCE: Instant = Instant.parse("2026-12-18T09:00:00Z")
    }
}
