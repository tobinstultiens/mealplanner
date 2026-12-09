package dev.tobins.mealplanner.app.accounts

import dev.tobins.mealplanner.api.Profile
import dev.tobins.mealplanner.api.ProfileState
import dev.tobins.mealplanner.app.FakeBackend
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString

/* The accounts' part of [FakeBackend]: the profile. */

/** `GET /api/profile`, and `PUT` which stores what was sent (the targets stay the fixed ones). */
internal fun FakeBackend.profileJson(method: String, sent: String): String {
    if (method == "PUT") {
        profile = json.decodeFromString<Profile>(sent)
        changes += "PUT /api/profile $sent"
    }
    return json.encodeToString(ProfileState(profile, targets.takeIf { profile != null }, targets.takeIf { profile != null }, 2400.takeIf { profile != null }))
}
