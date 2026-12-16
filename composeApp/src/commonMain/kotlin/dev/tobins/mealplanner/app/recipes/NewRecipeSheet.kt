package dev.tobins.mealplanner.app.recipes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Msg
import dev.tobins.mealplanner.app.runsInBrowser
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.appColors

/** A way to start a new recipe in the New recipe sheet: its name, the line under it, and what choosing it does. */
internal class NewRecipeWay(val title: Msg, val detail: Msg, val onChoose: () -> Unit)

/**
 * The ways to start a new recipe that the app has, in the order the sheet lists them (`docs/design/recipes-ux/Main.dc.html`):
 * "Paste a recipe", the paste screen ([onPaste], issue 536), "Type it", the empty editor ([onTypeIt]), and "Copy one of
 * mine" (issue 535), which asks which recipe ([onCopy]). "Ask Claude or ChatGPT" (issue 539, approved in words, not
 * drawn) is last: the screen with the request to share ([onAsk]); in a browser its line says the answer is pasted.
 */
internal fun newRecipeWays(onPaste: () -> Unit, onTypeIt: () -> Unit, onCopy: () -> Unit, onAsk: () -> Unit): List<NewRecipeWay> = listOf(
    NewRecipeWay(RecipesMsg.PASTE_RECIPE, RecipesMsg.PASTE_RECIPE_DETAIL, onPaste),
    NewRecipeWay(RecipesMsg.TYPE_IT, RecipesMsg.TYPE_IT_DETAIL, onTypeIt),
    NewRecipeWay(RecipesMsg.COPY_ONE, RecipesMsg.COPY_ONE_DETAIL, onCopy),
    NewRecipeWay(RecipesMsg.ASK_ASSISTANT, if (runsInBrowser()) RecipesMsg.ASK_ASSISTANT_DETAIL_BROWSER else RecipesMsg.ASK_ASSISTANT_DETAIL, onAsk),
)

/** "New recipe" from the Recipes tab (issue 533): a sheet from the bottom with the [ways] to start one, and "Cancel". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NewRecipeSheet(ways: List<NewRecipeWay>, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = SheetShape,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        dragHandle = null,
    ) {
        NewRecipeWays(ways, onCancel = onDismiss)
    }
}

private val SheetShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

/** The sheet's body: its title with "Cancel", then a row for each of the [ways], with a line above it. */
@Composable
internal fun NewRecipeWays(ways: List<NewRecipeWay>, onCancel: () -> Unit) {
    val t = LocalStrings.current
    val colors = MaterialTheme.appColors
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                t(RecipesMsg.NEW_RECIPE),
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.015).em),
            )
            TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 44.dp), colors = ButtonDefaults.textButtonColors(contentColor = colors.greenText)) {
                Text(t(CommonMsg.CANCEL), fontWeight = FontWeight.SemiBold)
            }
        }
        ways.forEach { way ->
            HorizontalDivider(color = colors.rowDivider)
            Column(
                Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(role = Role.Button, onClick = way.onChoose).padding(horizontal = 4.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            ) {
                Text(t(way.title), style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold))
                Text(t(way.detail), style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Normal, lineHeight = 17.sp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
