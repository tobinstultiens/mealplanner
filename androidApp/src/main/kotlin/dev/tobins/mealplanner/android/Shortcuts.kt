package dev.tobins.mealplanner.android

import android.content.Intent
import dev.tobins.mealplanner.app.tracking.Shortcut

/** The action of the shortcut "Scan a barcode" in `res/xml/shortcuts.xml`. */
internal const val ACTION_SCAN = "dev.tobins.mealplanner.action.SCAN"

/** The action of the shortcut "Log food" in `res/xml/shortcuts.xml`. */
internal const val ACTION_LOG_FOOD = "dev.tobins.mealplanner.action.LOG_FOOD"

/**
 * The screen the shortcut that sent this intent asks for. Only the two fixed actions count: the activity is exported, so any
 * other app can send it an intent, and nothing but the action is read from it (no data, no extra), so that no other app can
 * open another screen or put anything into the app this way. Null for every other intent.
 */
internal fun Intent.shortcut(): Shortcut? = when (action) {
    ACTION_SCAN -> Shortcut.SCAN
    ACTION_LOG_FOOD -> Shortcut.LOG_FOOD
    else -> null
}
