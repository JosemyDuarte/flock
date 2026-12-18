package dev.chemi.flock.mascot

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/**
 * Draws the mascot showing [face], filling [modifier]'s bounds on a black page. The caller owns the
 * background and the burn-in drift; this only draws the creature and its readout.
 */
@Composable
fun MascotFace(face: Face, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(face.mood.name, color = Color.White, style = MaterialTheme.typography.displayLarge)
    }
}
