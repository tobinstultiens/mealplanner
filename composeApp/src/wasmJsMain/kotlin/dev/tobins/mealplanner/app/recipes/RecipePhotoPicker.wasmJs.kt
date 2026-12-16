package dev.tobins.mealplanner.app.recipes

import androidx.compose.runtime.Composable

/** The browser offers no photo of a recipe: a recipe's photo is taken or chosen on the phone, and shown here as well. */
@Composable
actual fun rememberRecipePhotoPicker(onPicked: (ByteArray) -> Unit, onProblem: (PhotoProblem) -> Unit): RecipePhotoPicker? = null
