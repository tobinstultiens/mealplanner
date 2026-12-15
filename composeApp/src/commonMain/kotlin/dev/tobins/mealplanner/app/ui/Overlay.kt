package dev.tobins.mealplanner.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics

/*
 * A layer over the whole app (issue 521): what a screen shows over everything, such as the amount sheet with its dimming,
 * is drawn by the app's [OverlayHost] above the screen and its bottom bar, so that the dimming covers the bar too and a
 * screen reader reaches only the layer. A screen asks for it with [Overlay]; where there is no host (a screen drawn on its
 * own, in a test or a picture), the layer is drawn over the screen in its place.
 */

/** The layers shown over the app, in the order they were asked for. */
class Overlays internal constructor() {
    internal val shown = mutableStateListOf<Layer>()

    internal class Layer(val content: @Composable BoxScope.() -> Unit)
}

private val LocalOverlays = staticCompositionLocalOf<Overlays?> { null }

/** Draws [content] and, over all of it, the layers its screens ask for with [Overlay]; [content] is hidden from a screen reader while one is shown. */
@Composable
fun OverlayHost(content: @Composable () -> Unit) {
    val overlays = remember { Overlays() }
    CompositionLocalProvider(LocalOverlays provides overlays) {
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().then(if (overlays.shown.isNotEmpty()) Modifier.clearAndSetSemantics {} else Modifier)) { content() }
            // A screen's Scaffold (a Surface) gives what is drawn in it the theme's text colour; the host sits above the screens,
            // outside any Surface, so the layer gets it here, else its text would be Material's default black in dark too.
            CompositionLocalProvider(LocalContentColor provides contentColorFor(MaterialTheme.colorScheme.surface)) {
                overlays.shown.forEach { layer -> Box(Modifier.fillMaxSize()) { layer.content(this) } }
            }
        }
    }
}

/**
 * Shows [content] over the whole app while this is in the composition: in the [OverlayHost] when there is one, else in a
 * box that fills the place this is called in (inside a box over the screen).
 */
@Composable
fun Overlay(content: @Composable BoxScope.() -> Unit) {
    val overlays = LocalOverlays.current
    if (overlays == null) {
        Box(Modifier.fillMaxSize(), content = content)
        return
    }
    val latest by rememberUpdatedState(content)
    val layer = remember { Overlays.Layer { latest(this) } }
    DisposableEffect(overlays, layer) {
        overlays.shown += layer
        onDispose { overlays.shown -= layer }
    }
}
