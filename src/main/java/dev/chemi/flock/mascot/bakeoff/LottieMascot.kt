package dev.chemi.flock.mascot.bakeoff

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import com.airbnb.lottie.LottieProperty
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieClipSpec
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import com.airbnb.lottie.compose.rememberLottieDynamicProperties
import com.airbnb.lottie.compose.rememberLottieDynamicProperty
import dev.chemi.flock.R
import dev.chemi.flock.mascot.Face
import dev.chemi.flock.mascot.Mood
import dev.chemi.flock.mascot.pose

/**
 * The mascot as a Lottie animation, for the renderer bakeoff: the calm loop for most moods, the
 * gasping loop for Gasping and Hot, tinted with the mood's color. Not the shipped art.
 */
@Composable
fun LottieMascot(face: Face, modifier: Modifier) {
    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(R.raw.mascot_blob))
    val strong = face.mood == Mood.Gasping || face.mood == Mood.Hot
    val tint = rememberLottieDynamicProperties(
        rememberLottieDynamicProperty(LottieProperty.COLOR, face.mood.pose.color.toArgb(), "**", "Body", "Fill"),
    )
    LottieAnimation(
        composition,
        modifier = modifier,
        iterations = LottieConstants.IterateForever,
        clipSpec = LottieClipSpec.Marker(if (strong) "gasping" else "idle"),
        dynamicProperties = tint,
    )
}
