package dev.tobins.mealplanner.android

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Where the shortcuts of a long press on the icon land (issue 526), and hand their action on to [MainActivity].
 *
 * The launcher starts a shortcut with the flags new task, clear task and task on home. Clear task finishes the task's
 * activities, [MainActivity] among them, and starts a new one with no saved state: what was typed and not saved in the profile
 * or the recipe editor would be lost. This activity has a task of its own (no task affinity), so that is the task cleared,
 * which holds nothing; it starts [MainActivity] with only new task, which singleTask turns into a new intent for the one
 * that runs, left as it is.
 */
class ShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Only the two fixed actions are handed on, as they are: nothing else of the intent goes with them.
        val action = intent?.takeIf { it.shortcut() != null }?.action
        if (action != null) startActivity(Intent(this, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}
