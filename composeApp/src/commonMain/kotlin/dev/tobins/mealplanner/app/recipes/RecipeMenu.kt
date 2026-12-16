package dev.tobins.mealplanner.app.recipes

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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.appColors

/** What the menu of a recipe's page does; the page says what each choice runs. */
internal class RecipeMenuActions(
    val onDuplicate: () -> Unit,
    val onCook: () -> Unit,
    /** "Not a meal" for a meal, "A meal after all" for a recipe that is not. */
    val onMeal: (Boolean) -> Unit,
    val onDelete: () -> Unit,
)

/**
 * The menu of one of my recipes (issue 535, `docs/design/recipes-ux/Recipe.dc.html`): a sheet from the bottom with the
 * recipe's [title] and "Cancel", and "Duplicate", "Cook", "Not a meal" (or, for a recipe that is not a meal, "A meal after
 * all") and "Delete", each with a line under it. Choosing one closes the sheet. "Cook" is there only where the recipe has
 * something to cook by ([canCook]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecipeMenuSheet(title: String, isMeal: Boolean, canCook: Boolean, actions: RecipeMenuActions, onDismiss: () -> Unit) {
    ChoiceSheet(onDismiss) {
        RecipeMenu(title, isMeal, canCook, actions, onDismiss)
    }
}

/** The menu's body, apart from its sheet, so that a picture shows it on its own. */
@Composable
internal fun RecipeMenu(title: String, isMeal: Boolean, canCook: Boolean, actions: RecipeMenuActions, onDismiss: () -> Unit) {
    val t = LocalStrings.current
    fun choose(action: () -> Unit) = { onDismiss(); action() }
    SheetColumn {
        SheetHeader(title, onDismiss, MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold))
        SheetRow(t(RecipesMsg.DUPLICATE), t(RecipesMsg.DUPLICATE_DETAIL), onClick = choose(actions.onDuplicate))
        if (canCook) SheetRow(t(RecipesMsg.COOK), t(RecipesMsg.COOK_DETAIL), onClick = choose(actions.onCook))
        if (isMeal) {
            SheetRow(t(RecipesMsg.NOT_A_MEAL), t(RecipesMsg.NOT_A_MEAL_DETAIL), onClick = choose { actions.onMeal(false) })
        } else {
            SheetRow(t(RecipesMsg.A_MEAL), t(RecipesMsg.A_MEAL_DETAIL), onClick = choose { actions.onMeal(true) })
        }
        // The design's red for an action that removes; the theme's role for it is the error colour.
        SheetRow(t(RecipesMsg.DELETE), t(RecipesMsg.DELETE_DETAIL), color = MaterialTheme.colorScheme.error, onClick = choose(actions.onDelete))
    }
}

/** What the choices of a recipe's photo do; the page says what each runs. */
internal class PhotoMenuActions(val onTake: () -> Unit, val onChoose: () -> Unit, val onRemove: () -> Unit)

/**
 * The choices of a recipe's photo (issue 538), as a sheet from the bottom like the recipe's menu: "Take a photo" where the
 * phone has a camera ([canPhotograph]), "Choose a photo", and "Remove the photo" where the recipe has a picture
 * ([canRemove]). Choosing one closes the sheet.
 */
@Composable
internal fun PhotoMenuSheet(title: String, canPhotograph: Boolean, canRemove: Boolean, actions: PhotoMenuActions, onDismiss: () -> Unit) {
    ChoiceSheet(onDismiss) {
        PhotoMenu(title, canPhotograph, canRemove, actions, onDismiss)
    }
}

/** The photo's choices apart from their sheet, so that a picture shows them on their own. */
@Composable
internal fun PhotoMenu(title: String, canPhotograph: Boolean, canRemove: Boolean, actions: PhotoMenuActions, onDismiss: () -> Unit) {
    val t = LocalStrings.current
    fun choose(action: () -> Unit) = { onDismiss(); action() }
    SheetColumn {
        SheetHeader(title, onDismiss, MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold))
        if (canPhotograph) SheetRow(t(RecipesMsg.PHOTO_TAKE), t(RecipesMsg.PHOTO_TAKE_DETAIL), onClick = choose(actions.onTake))
        SheetRow(t(RecipesMsg.PHOTO_CHOOSE), t(RecipesMsg.PHOTO_CHOOSE_DETAIL), onClick = choose(actions.onChoose))
        if (canRemove) {
            SheetRow(t(RecipesMsg.PHOTO_REMOVE), t(RecipesMsg.PHOTO_REMOVE_DETAIL), color = MaterialTheme.colorScheme.error, onClick = choose(actions.onRemove))
        }
    }
}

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

/** A sheet's [title] in [style], and "Cancel" at its end ([onCancel]). */
@Composable
internal fun SheetHeader(title: String, onCancel: () -> Unit, style: TextStyle) {
    val t = LocalStrings.current
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), style = style, maxLines = 2, overflow = TextOverflow.Ellipsis)
        TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 44.dp), colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.appColors.greenText)) {
            Text(t(CommonMsg.CANCEL), fontWeight = FontWeight.SemiBold)
        }
    }
}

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
