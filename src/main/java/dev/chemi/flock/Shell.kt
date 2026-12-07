package dev.chemi.flock

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import dev.chemi.flock.ui.FlockTheme
import kotlinx.coroutines.delay

/** Which panel shows beside the current screen. */
enum class Panel { NONE, SCREEN, APP }

/**
 * Swipes between the visible [screens]. A tap toggles the current screen's settings, a long press
 * opens the app settings, and back closes whichever is open. Swiping is off while a panel shows,
 * so a tap on the screen is the only way out besides back and the close button.
 */
@Composable
fun FlockApp(screens: List<LoadedScreen<*>>, app: Stored<AppSettings>) {
    val registry = screens.map { it.id }
    val visible = app.value.visible(registry).map { id -> screens.first { it.id == id } }
    val pager = rememberPagerState(initialPage = visible.indexOfFirst { it.id == app.value.current }.coerceAtLeast(0)) {
        visible.size
    }
    var panel by rememberSaveable { mutableStateOf(Panel.NONE) }
    val current = visible[pager.currentPage.coerceIn(visible.indices)]

    // The screen being shown is remembered, and stays shown when the order or the hidden set changes.
    // Setting it from outside, as a notification tap does, moves to that screen.
    val visibleIds = visible.map { it.id }
    val latestIds by rememberUpdatedState(visibleIds)
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { page ->
            latestIds.getOrNull(page)?.let { id -> if (id != app.value.current) app.update { it.copy(current = id) } }
        }
    }
    LaunchedEffect(visibleIds, app.value.current) {
        val index = visibleIds.indexOf(app.value.current)
        if (index >= 0 && index != pager.currentPage) pager.scrollToPage(index)
    }

    BackHandler(enabled = panel != Panel.NONE) { panel = Panel.NONE }
    FlockTheme {
        Row(Modifier.fillMaxSize().background(Color.Black)) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { panel = if (panel == Panel.NONE) Panel.SCREEN else Panel.NONE },
                            onLongPress = { panel = Panel.APP },
                        )
                    },
            ) {
                HorizontalPager(
                    state = pager,
                    userScrollEnabled = panel == Panel.NONE,
                    key = { visible[it].id },
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    visible[page].Content(settingsOpen = panel == Panel.SCREEN && page == pager.currentPage)
                }
                PageDots(count = visible.size, current = pager.currentPage, swiping = pager.isScrollInProgress)
            }
            AnimatedVisibility(panel != Panel.NONE) {
                SidePanel(
                    panel = panel,
                    screen = current,
                    app = app,
                    registry = registry,
                    onPanel = { panel = it },
                    modifier = Modifier.width(PANEL_WIDTH).fillMaxHeight(),
                )
            }
        }
    }
}

/**
 * The settings beside the screen: a header with the panel's title, a switch between the current
 * screen's settings and the app settings, and a close button, over the scrolling body.
 */
@Composable
private fun SidePanel(
    panel: Panel,
    screen: LoadedScreen<*>,
    app: Stored<AppSettings>,
    registry: List<String>,
    onPanel: (Panel) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (panel == Panel.APP) {
                    IconButton(onClick = { onPanel(Panel.SCREEN) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to ${screen.screen.title}")
                    }
                }
                Text(
                    if (panel == Panel.APP) "Screens" else screen.screen.title,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                if (panel == Panel.SCREEN) {
                    TextButton(onClick = { onPanel(Panel.APP) }) { Text("Screens") }
                }
                IconButton(onClick = { onPanel(Panel.NONE) }) {
                    Icon(Icons.Default.Close, contentDescription = "Close settings")
                }
            }
            when (panel) {
                Panel.SCREEN -> screen.Settings()
                Panel.APP -> AppSettingsPanel(app.value, registry, app::update)
                Panel.NONE -> Unit
            }
        }
    }
}

/** One dot per screen, shown while swiping and for a moment after, then gone so nothing burns in. */
@Composable
private fun BoxScope.PageDots(count: Int, current: Int, swiping: Boolean) {
    if (count < 2) return
    var shown by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(swiping, current) {
        shown = true
        if (!swiping) {
            delay(DOTS_LINGER_MS)
            shown = false
        }
    }
    AnimatedVisibility(
        shown,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(count) { i ->
                val color by animateColorAsState(
                    if (i == current) Color.White else Color.White.copy(alpha = 0.3f),
                    label = "dot",
                )
                Box(Modifier.size(7.dp).background(color, CircleShape))
            }
        }
    }
}

private val PANEL_WIDTH = 380.dp
private const val DOTS_LINGER_MS = 1500L
