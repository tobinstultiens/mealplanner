package dev.tobins.mealplanner.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.focus.Focusability
import androidx.compose.ui.focus.getFocusedRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import dev.tobins.mealplanner.app.fromOnScreenKeyboard
import dev.tobins.mealplanner.app.isTextFieldFocused
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Thickness of the ring, and the gap between it and the control it surrounds. */
private val RingWidth = 3.dp
private val RingGap = 2.dp

/** The corners are rounded like the control up to this, so a round icon button gets a circle and a wide button a pill. */
private val RingCorner = 20.dp

/**
 * Draws a ring in the theme's primary colour around whichever control has keyboard focus.
 * Material's own focus cue is a faint tint of the control, barely visible on a light screen;
 * the ring sits outside the control, so it also shows on one filled with the primary colour.
 * It is meant for the root of the app: the ring is found through the focus system, so every
 * clickable, button, switch and text field gets it without changes at its call site. It only shows
 * while the keyboard is what the user last used: a tap does not focus a control, but a mouse click
 * does, and the ring would stay on the row, chip or tab that was clicked. A text field in the browser has none:
 * Material's own focus line is clear on it, and a ring around it would run through its label. It is kept inside the window,
 * so that a control at the window's edge (the bottom tabs) does not have it cut off.
 */
@Composable
fun Modifier.focusRing(): Modifier {
    val color = MaterialTheme.colorScheme.primary
    val watch = remember { RingWatch() }
    return this
        // Only watching: neither a key nor a pointer event is consumed here.
        .onPreviewKeyEvent {
            // Typing on the screen's keyboard (its delete is a key event) is no moving of the focus by keyboard.
            if (!fromOnScreenKeyboard(it)) watch.byKeyboard.value = true
            // A key may scroll the content under the ring.
            watch.onActivity()
            false
        }
        .pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    // A press, not a move: the mouse passing over the window does not hide a ring the keyboard put there.
                    if (event.type == PointerEventType.Press) watch.byKeyboard.value = false
                    // A wheel or a drag may scroll the content under the ring.
                    watch.onActivity()
                }
            }
        }
        .then(FocusRingElement(color, watch))
}

/** What the ring's modifiers share: whether the keyboard was used last, and the node to tell that the content may have moved. */
private class RingWatch {
    val byKeyboard = mutableStateOf(false)
    var onActivity: () -> Unit = {}
}

private data class FocusRingElement(val color: Color, val watch: RingWatch) : ModifierNodeElement<FocusRingNode>() {
    override fun create() = FocusRingNode(color, watch)

    override fun update(node: FocusRingNode) {
        node.color = color
        node.invalidateDraw()
    }
}

/** How many frames in a row the focused control must stand still before the ring is no longer placed again. */
private const val QuietFrames = 5

/**
 * Draws the ring. It is a focus target that cannot take the focus itself (like `focusGroup`), so that it can ask where the
 * focused control below it is ([getFocusedRect], which replaced `onFocusedBoundsChanged`) at the moment it draws.
 * That rectangle is no state the drawing can watch and Compose 1.13 has no call for "the focused control moved", so the
 * ring is placed again every frame while it may be moving, until the control has stood still for [QuietFrames] frames:
 * after a change of focus (the control may be scrolling into view), a key or a pointer event (the content may be scrolling).
 */
private class FocusRingNode(var color: Color, private val watch: RingWatch) : DelegatingNode(), DrawModifierNode, FocusEventModifierNode {
    private val target: FocusTargetModifierNode = delegate(FocusTargetModifierNode(Focusability.Never))
    private var following: Job? = null
    private var quiet = 0

    override fun onAttach() {
        watch.onActivity = { if (watch.byKeyboard.value && target.getFocusedRect() != null) follow() }
    }

    override fun onDetach() {
        watch.onActivity = {}
        following?.cancel()
        following = null
    }

    override fun onFocusEvent(focusState: FocusState) = follow()

    private fun follow() {
        quiet = 0
        if (following?.isActive == true) return
        following = coroutineScope.launch {
            var last = target.getFocusedRect()
            while (quiet < QuietFrames) {
                invalidateDraw()
                withFrameNanos { }
                val now = target.getFocusedRect()
                quiet = if (now == last) quiet + 1 else 0
                last = now
            }
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val bounds = target.getFocusedRect()?.takeIf { watch.byKeyboard.value && !isTextFieldFocused() } ?: return
        val inside = Rect(Offset.Zero, size).deflate(RingWidth.toPx() / 2)
        val wanted = bounds.inflate((RingGap + RingWidth / 2).toPx())
        val rect = Rect(maxOf(wanted.left, inside.left), maxOf(wanted.top, inside.top), minOf(wanted.right, inside.right), minOf(wanted.bottom, inside.bottom))
        drawRoundRect(
            color = color,
            topLeft = rect.topLeft,
            size = rect.size,
            cornerRadius = CornerRadius(minOf(RingCorner.toPx(), rect.minDimension / 2)),
            style = Stroke(RingWidth.toPx()),
        )
    }
}
