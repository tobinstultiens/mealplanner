package dev.tobins.mealplanner.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.app.LocalStrings

/*
 * The parts of a sheet from the bottom that offers a few choices: a recipe's menu, its photo, the setting of a food on the
 * shopping list.
 */

/** A sheet from the bottom on the card colour, with the rounded top of the design's sheets and no handle. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChoiceSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = SheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        dragHandle = null,
        content = content,
    )
}

private val SheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

/** The column a sheet's header and rows stand in, with the sheet's margins. */
@Composable
internal fun SheetColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = content,
    )
}

/**
 * A sheet's [title] in [style], and "Cancel" at its end ([onCancel]). The title wraps and is never cut off: it names what the
 * choices are about. At a large font "Cancel" is under it, as beside it the title's words would break in the middle. So the
 * header can be tall, and its sheet has to scroll.
 */
@Composable
internal fun SheetHeader(title: String, onCancel: () -> Unit, style: TextStyle) {
    val t = LocalStrings.current
    val below = LocalDensity.current.fontScale > MAX_FONT_SCALE_BESIDE
    val cancel: @Composable (Modifier) -> Unit = { modifier ->
        TextButton(onClick = onCancel, modifier = modifier.heightIn(min = 44.dp), colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.appColors.greenText)) {
            Text(t(CommonMsg.CANCEL), fontWeight = FontWeight.SemiBold)
        }
    }
    val margin = Modifier.fillMaxWidth().padding(bottom = 6.dp)
    if (below) {
        Column(margin) {
            Text(title, style = style)
            cancel(Modifier.align(Alignment.End))
        }
    } else {
        Row(margin, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = style)
            cancel(Modifier)
        }
    }
}

private const val MAX_FONT_SCALE_BESIDE = 1.5f

/** A choice of a sheet: a line above it, its [title] (in [color], the text colour when unspecified) and a muted [detail] under it. */
@Composable
internal fun SheetRow(title: String, detail: String?, color: Color = Color.Unspecified, onClick: () -> Unit) {
    HorizontalDivider(color = MaterialTheme.appColors.rowDivider)
    Column(
        Modifier.fillMaxWidth().heightIn(min = 58.dp).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 4.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), color = color)
        detail?.let {
            Text(it, style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Normal, lineHeight = 17.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
