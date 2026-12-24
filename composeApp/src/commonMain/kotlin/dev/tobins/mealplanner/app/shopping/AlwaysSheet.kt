package dev.tobins.mealplanner.app.shopping

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.api.ShoppingAlways
import dev.tobins.mealplanner.api.ShoppingRow
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Msg
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.ChoiceSheet
import dev.tobins.mealplanner.app.ui.SheetColumn
import dev.tobins.mealplanner.app.ui.SheetHeader
import dev.tobins.mealplanner.app.ui.SheetRow
import dev.tobins.mealplanner.app.ui.appColors

/**
 * The sheet of a food on the shopping list (issue 784), opened by a long press on its row or a tap on its name under "Probably
 * at home": what counts for it every week, and "Clear the product" when it goes by one. Choosing closes the sheet.
 */
@Composable
internal fun AlwaysSheet(row: ShoppingRow, session: ShoppingSession, onDismiss: () -> Unit) {
    val food = row.foodId ?: return
    ChoiceSheet(onDismiss) {
        // At the largest font the choices are taller than a small phone.
        Column(Modifier.verticalScroll(rememberScrollState())) {
            AlwaysChoice(
                row,
                online = session.canChangeExtras,
                enabled = session.canChangeExtras && !session.isMoving(food),
                onChoose = { onDismiss(); session.setAlways(food, it) },
                onClearProduct = { onDismiss(); session.clearProduct(food) },
                onDismiss = onDismiss,
            )
        }
    }
}

/** The sheet's body apart from the sheet, so that a picture shows it on its own; not [online] it says why nothing can be chosen. */
@Composable
internal fun AlwaysChoice(
    row: ShoppingRow,
    online: Boolean,
    enabled: Boolean,
    onChoose: (ShoppingAlways?) -> Unit,
    onClearProduct: () -> Unit,
    onDismiss: () -> Unit,
) {
    val t = LocalStrings.current
    SheetColumn {
        SheetHeader(row.name, onDismiss, MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold))
        Text(
            t(if (online) ShoppingMsg.ALWAYS_EVERY_WEEK else ShoppingMsg.ALWAYS_NEEDS_CONNECTION),
            Modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.selectableGroup()) {
            Choice(ShoppingMsg.ALWAYS_RULE, ShoppingMsg.ALWAYS_RULE_DETAIL, row.always == null, enabled) { onChoose(null) }
            Choice(ShoppingMsg.ALWAYS_AT_HOME, ShoppingMsg.ALWAYS_AT_HOME_DETAIL, row.always == ShoppingAlways.AT_HOME, enabled) { onChoose(ShoppingAlways.AT_HOME) }
            Choice(ShoppingMsg.ALWAYS_BUY, ShoppingMsg.ALWAYS_BUY_DETAIL, row.always == ShoppingAlways.BUY, enabled) { onChoose(ShoppingAlways.BUY) }
        }
        row.product?.let { SheetRow(t(ShoppingMsg.PRODUCT_CLEAR), it.name, onClick = onClearProduct) }
    }
}

/** One of the three, drawn as a [SheetRow] with a radio button before it; the whole row is the target. */
@Composable
private fun Choice(title: Msg, detail: Msg, selected: Boolean, enabled: Boolean, onChoose: () -> Unit) {
    val t = LocalStrings.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    HorizontalDivider(color = MaterialTheme.appColors.rowDivider)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 58.dp).selectable(selected, enabled, Role.RadioButton, onClick = onChoose).padding(horizontal = 4.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null, enabled = enabled)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(t(title), style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold), color = if (enabled) MaterialTheme.colorScheme.onSurface else muted)
            Text(t(detail), style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Normal, lineHeight = 17.sp), color = muted)
        }
    }
}

/** What the bar with "Undo" says was set. */
internal fun AlwaysDone.text(strings: Strings): String = strings(
    when (after) {
        ShoppingAlways.AT_HOME -> ShoppingMsg.ALWAYS_AT_HOME_DONE
        ShoppingAlways.BUY -> ShoppingMsg.ALWAYS_BUY_DONE
        null -> ShoppingMsg.ALWAYS_RULE_DONE
    },
    name,
)
