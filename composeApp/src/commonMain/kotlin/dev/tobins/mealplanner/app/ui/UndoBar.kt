package dev.tobins.mealplanner.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.app.LocalStrings

/**
 * The bar that says what was just done ([message]) and offers "Undo" ([onUndo]) for as long as the caller shows it, as
 * `docs/design/log-ux/Main.dc.html` draws it: the text colour as its ground, the text on forest as its words and lime for
 * the action. In dark the text colour is light, so the bar takes the forest ground there. It says nothing of when it goes:
 * the caller shows it for a few seconds and leaves it out after. A screen reader announces it when it appears.
 */
@Composable
fun UndoBar(message: String, onUndo: () -> Unit, modifier: Modifier = Modifier) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val app = MaterialTheme.appColors
    val shape = RoundedCornerShape(14.dp)
    val ground = if (colors.background.luminance() > 0.5f) colors.onSurface else app.forest
    Row(
        modifier.fillMaxWidth().shadow(8.dp, shape).clip(shape).background(ground).heightIn(min = 48.dp).padding(start = 16.dp, end = 6.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            message,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium.numeric().copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, lineHeight = 17.sp),
            color = app.onForest,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Box(Modifier.heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onUndo).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
            Text(
                t(CommonMsg.UNDO),
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                color = app.lime,
                maxLines = 1,
            )
        }
    }
}
