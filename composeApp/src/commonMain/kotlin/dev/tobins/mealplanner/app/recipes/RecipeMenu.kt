package dev.tobins.mealplanner.app.recipes

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.ui.ChoiceSheet
import dev.tobins.mealplanner.app.ui.SheetColumn
import dev.tobins.mealplanner.app.ui.SheetHeader
import dev.tobins.mealplanner.app.ui.SheetRow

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
@Composable
internal fun RecipeMenuSheet(title: String, isMeal: Boolean, canCook: Boolean, actions: RecipeMenuActions, onDismiss: () -> Unit) {
    ChoiceSheet(onDismiss) {
        RecipeMenu(title, isMeal, canCook, actions, onDismiss)
    }
}

/** The menu's body, apart from its sheet, so that a picture shows it on its own; it scrolls when a long name leaves no room. */
@Composable
internal fun RecipeMenu(title: String, isMeal: Boolean, canCook: Boolean, actions: RecipeMenuActions, onDismiss: () -> Unit) {
    val t = LocalStrings.current
    fun choose(action: () -> Unit) = { onDismiss(); action() }
    Box(Modifier.verticalScroll(rememberScrollState())) {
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

/** The photo's choices apart from their sheet, so that a picture shows them on their own; they scroll as the menu does. */
@Composable
internal fun PhotoMenu(title: String, canPhotograph: Boolean, canRemove: Boolean, actions: PhotoMenuActions, onDismiss: () -> Unit) {
    val t = LocalStrings.current
    fun choose(action: () -> Unit) = { onDismiss(); action() }
    Box(Modifier.verticalScroll(rememberScrollState())) {
        SheetColumn {
            SheetHeader(title, onDismiss, MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold))
            if (canPhotograph) SheetRow(t(RecipesMsg.PHOTO_TAKE), t(RecipesMsg.PHOTO_TAKE_DETAIL), onClick = choose(actions.onTake))
            SheetRow(t(RecipesMsg.PHOTO_CHOOSE), t(RecipesMsg.PHOTO_CHOOSE_DETAIL), onClick = choose(actions.onChoose))
            if (canRemove) {
                SheetRow(t(RecipesMsg.PHOTO_REMOVE), t(RecipesMsg.PHOTO_REMOVE_DETAIL), color = MaterialTheme.colorScheme.error, onClick = choose(actions.onRemove))
            }
        }
    }
}
