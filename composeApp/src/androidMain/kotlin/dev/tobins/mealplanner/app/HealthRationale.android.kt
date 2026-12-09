package dev.tobins.mealplanner.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.tobins.mealplanner.app.accounts.AccountsMsg
import dev.tobins.mealplanner.app.ui.MealPlannerTheme

/**
 * What Health Connect shows when the person asks why the app reads their weight (issue 506): one short text in the app's
 * language and theme as [storage] has them. Health Connect refuses to ask for the permission of an app with no such place.
 */
@Composable
fun HealthPermissionRationale(storage: SettingsStorage) {
    val t = Strings.of(storage.appLanguage(), deviceLocaleTag())
    val dark = when (storage.themeMode()) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    MealPlannerTheme(dark, storage.systemColors()) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding().padding(24.dp)) {
                Text(t(AccountsMsg.HEALTH_RATIONALE_TITLE), style = MaterialTheme.typography.headlineSmall)
                Text(t(AccountsMsg.HEALTH_RATIONALE_TEXT), Modifier.padding(top = 16.dp), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
