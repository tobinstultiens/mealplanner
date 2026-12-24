package dev.tobins.mealplanner.app.recipes

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.ui.ChoiceSheet
import dev.tobins.mealplanner.app.ui.SheetColumn
import dev.tobins.mealplanner.app.ui.SheetHeader
import dev.tobins.mealplanner.app.ui.SheetRow

/**
 * "Copy one of mine" (issue 535): a sheet that asks which of [mine] to start from, each as a row with its name and the line
 * "My recipes" gives it; [onChoose] makes the copy. The design draws the row of the New recipe sheet and not this sheet: it
 * is the New recipe sheet's form, so the person stays in the same kind of place.
 */
@Composable
internal fun CopyOneOfMineSheet(mine: List<RecipeSummary>, onChoose: (RecipeSummary) -> Unit, onDismiss: () -> Unit) {
    ChoiceSheet(onDismiss) { CopyOneOfMine(mine, onChoose, onDismiss) }
}

/** The sheet's body, apart from its sheet, so that a picture shows it on its own; it scrolls when the recipes are many. */
@Composable
internal fun CopyOneOfMine(mine: List<RecipeSummary>, onChoose: (RecipeSummary) -> Unit, onCancel: () -> Unit) {
    val t = LocalStrings.current
    Box(Modifier.verticalScroll(rememberScrollState())) {
        SheetColumn {
            SheetHeader(
                t(RecipesMsg.COPY_ONE), onCancel,
                MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.015).em),
            )
            if (mine.isEmpty()) {
                Text(
                    t(RecipesMsg.NOTHING_TO_COPY),
                    Modifier.heightIn(min = 58.dp).padding(horizontal = 4.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            mine.forEach { recipe -> SheetRow(recipe.title, recipe.mineFacts(t)) { onChoose(recipe) } }
        }
    }
}
