package dev.tobins.mealplanner.app.ui

import androidx.compose.runtime.saveable.Saver
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/**
 * Keeps a [T] in the saved instance state as JSON, so that what a screen or dialog holds (a row being typed, a product's
 * draft) is still there when Android re-creates the activity (font size, dark mode, rotation), as the screens keep their place.
 */
fun <T> jsonSaver(serializer: KSerializer<T>): Saver<T, String> =
    Saver(save = { Json.encodeToString(serializer, it) }, restore = { Json.decodeFromString(serializer, it) })
