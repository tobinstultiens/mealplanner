package dev.tobins.mealplanner.app.accounts

import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import dev.tobins.mealplanner.app.AppLanguage
import dev.tobins.mealplanner.app.AppUpdate
import dev.tobins.mealplanner.app.AppUpdates
import dev.tobins.mealplanner.app.HealthBackground
import dev.tobins.mealplanner.app.HealthWeightSettings
import dev.tobins.mealplanner.app.HealthWeightStatus
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.NotificationKind
import dev.tobins.mealplanner.app.NotificationSettings
import dev.tobins.mealplanner.app.ServerSettings
import dev.tobins.mealplanner.app.ThemeMode
import dev.tobins.mealplanner.app.UpdateDialog
import dev.tobins.mealplanner.app.UpdateInstaller
import dev.tobins.mealplanner.app.msg
import dev.tobins.mealplanner.app.notificationOn
import dev.tobins.mealplanner.app.prices.OfferExclusionQueue
import dev.tobins.mealplanner.app.prices.chooseWithUndo
import dev.tobins.mealplanner.app.ui.SwitchRow
import dev.tobins.mealplanner.app.saveNotificationOn
import dev.tobins.mealplanner.app.shopping.ShopsInUse
import dev.tobins.mealplanner.app.ui.failureSentence
import dev.tobins.mealplanner.app.ui.shortName
import dev.tobins.mealplanner.app.systemColorsAvailable
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.ErrorBanner
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.Spacing
import dev.tobins.mealplanner.app.ui.SubScreen
import dev.tobins.mealplanner.app.ui.load
import dev.tobins.mealplanner.app.ui.warning
import dev.tobins.mealplanner.app.updateCheckFailure
import kotlinx.coroutines.launch
import dev.tobins.mealplanner.app.ui.AppCard
import dev.tobins.mealplanner.app.ui.AppTextField
import dev.tobins.mealplanner.app.ui.PrimaryButton
import dev.tobins.mealplanner.app.ui.SecondaryButton

/**
 * App settings in cards: the server address (first while not logged in, when the login screen's
 * "Change server" opened it; it can be tested before saving), the account, light or dark and (on
 * Android 12+) the wallpaper colours, which apply at once, and the app version.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ServerSettingsScreen(
    current: ServerSettings,
    /** Who is logged in, when known. */
    account: String?,
    loggedIn: Boolean,
    loginError: String?,
    /** A login is being started or its answer swapped for tokens: Log in waits, as on the login screen. */
    loggingIn: Boolean,
    /** Saves [ServerSettings] and opens the login page of that server's identity provider. */
    onLogin: (ServerSettings) -> Unit,
    onLogout: () -> Unit,
    updater: UpdateInstaller?,
    theme: ThemeMode,
    onTheme: (ThemeMode) -> Unit,
    language: AppLanguage,
    onLanguage: (AppLanguage) -> Unit,
    /** Whether the colours come from the wallpaper; the switch shows only where the device has them. */
    systemColors: Boolean,
    onSystemColors: (Boolean) -> Unit,
    /** The stores the account shops at: the same state and save path as the per-store shopping list. */
    accountShops: AccountShops,
    onSave: (ServerSettings) -> Unit,
    onBack: () -> Unit,
    /** The update notification's switch and the system's permission; null where the app posts none (the web). */
    notifications: NotificationSettings? = null,
    /** The account's "Not this ingredient" list, shown in the Shopping card while logged in. */
    exclusions: OfferExclusionQueue? = null,
    /** The switch for weighings from Health Connect and what the platform says of it; null where there is none (the web). */
    healthWeights: HealthWeightSettings? = null,
) {
    val t = LocalStrings.current
    var url by remember { mutableStateOf(current.url) }
    val scope = rememberCoroutineScope()
    val latestStrings by rememberUpdatedState(t)
    val connection = remember { ConnectionCheck(::connectionServer, scope, { latestStrings }) }
    val snackbar = remember { SnackbarHostState() }
    val draft = ServerSettings(url.trim().trimEnd('/'))
    val urlValid = draft.url.startsWith("http://") || draft.url.startsWith("https://")

    SubScreen(t(CommonMsg.SETTINGS), onBack, snackbar) { padding ->
        // Without an account the server comes first: nothing else works until it is set.
        val server: @Composable () -> Unit = {
            SettingsCard(t(AccountsMsg.CARD_SERVER)) {
                AppTextField(
                    url, { url = it; connection.forget() },
                    label = { Text(t(AccountsMsg.SERVER_ADDRESS)) },
                    supportingText = { Text(t(AccountsMsg.SERVER_ADDRESS_HINT)) },
                    isError = url.isNotBlank() && !urlValid,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.BetweenCards)) {
                    SecondaryButton(
                        enabled = urlValid && !connection.testing,
                        onClick = { connection.test(draft) },
                    ) { Text(if (connection.testing) t(AccountsMsg.TESTING) else t(AccountsMsg.TEST_CONNECTION)) }
                    PrimaryButton(enabled = urlValid && draft != current, onClick = { onSave(draft) }) { Text(t(CommonMsg.SAVE)) }
                }
                connection.result?.let {
                    if (it.ok) Text(it.text, style = MaterialTheme.typography.bodyMedium)
                    else ErrorBanner(t(AccountsMsg.CANNOT_REACH), it.text)
                }
            }
        }
        Column(
            Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(Spacing.ScreenEdge),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Opened from the login screen to change the server: that comes first.
            if (!loggedIn) server()
            SettingsCard(t(AccountsMsg.CARD_ACCOUNT)) {
                if (loggedIn) {
                    Text(if (account != null) t(AccountsMsg.LOGGED_IN_AS, account) else t(AccountsMsg.LOGGED_IN), style = MaterialTheme.typography.bodyMedium)
                    SecondaryButton(onClick = onLogout) { Text(t(AccountsMsg.LOG_OUT)) }
                } else {
                    Text(
                        t(AccountsMsg.LOGIN_EXPLAIN),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    PrimaryButton(enabled = urlValid && !loggingIn, onClick = { onLogin(draft) }) {
                        Text(if (loggingIn) t(AccountsMsg.LOGGING_IN) else t(AccountsMsg.LOG_IN))
                    }
                }
                loginError?.let { ErrorBanner(t(AccountsMsg.COULD_NOT_LOG_IN), it) }
            }
            SettingsCard(t(AccountsMsg.CARD_APPEARANCE)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.Related)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(selected = theme == mode, onClick = { onTheme(mode) }, label = { Text(t(mode.msg())) })
                    }
                }
                Text(t(AccountsMsg.LANGUAGE), style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.Related)) {
                    AppLanguage.entries.forEach { option ->
                        FilterChip(selected = language == option, onClick = { onLanguage(option) }, label = { Text(t(option.msg())) })
                    }
                }
                if (systemColorsAvailable()) {
                    SwitchRow(t(AccountsMsg.SYSTEM_COLORS), t(AccountsMsg.SYSTEM_COLORS_HINT), systemColors, onChange = onSystemColors)
                }
            }
            if (loggedIn) {
                var shopsError by remember { mutableStateOf<String?>(null) }
                SettingsCard(t(AccountsMsg.CARD_SHOPPING)) {
                    ShopsInUse(
                        accountShops.stores,
                        onChange = { chosen ->
                            scope.launch {
                                when (val result = load { accountShops.choose(chosen) }) {
                                    // No answer in time: the stores as the server has them are shown, and that is said.
                                    is Load.Ready -> {
                                        shopsError = null
                                        result.value?.let { snackbar.showSnackbar(it) }
                                    }
                                    is Load.Failed -> shopsError = failureSentence(result)
                                    Load.Loading -> Unit
                                }
                            }
                        },
                        modifier = Modifier,
                    )
                    shopsError?.let { ErrorBanner(t(AccountsMsg.SHOPS_SAVE_FAILED_TITLE), it) }
                    exclusions?.let { ExcludedOffers(it, snackbar) }
                }
            }
            healthWeights?.let { HealthWeightCard(it) }
            notifications?.let { NotificationsCard(it) }
            if (updater != null) AppVersionSection(updater)
            if (loggedIn) server()
        }
    }
}

/**
 * The account's "Not this ingredient" list (issue 316), the newest first, each with "Take back", which asks nothing: the
 * snackbar that follows has Undo. Read from the device, so it shows without a connection too, and asked for again when
 * shown, as another device on the account may have changed it. One made here that the server does not have yet says so.
 */
@Composable
internal fun ExcludedOffers(exclusions: OfferExclusionQueue, snackbar: SnackbarHostState) {
    val t = LocalStrings.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(exclusions) { exclusions.refresh() }
    val shown = exclusions.inEffect
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.Tight)) {
        Text(t(CommonMsg.NOT_THIS_INGREDIENT), style = MaterialTheme.typography.labelLarge)
        Text(
            t(if (shown.isEmpty()) AccountsMsg.EXCLUSIONS_NONE else AccountsMsg.EXCLUSIONS_HINT),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        shown.forEach { exclusion ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(exclusion.title, style = MaterialTheme.typography.bodyMedium)
                    val counted = t(AccountsMsg.EXCLUDED_FROM, exclusion.store.shortName(), exclusion.ingredientName)
                    Text(
                        if (exclusions.isWaiting(exclusion)) "$counted · ${t(AccountsMsg.EXCLUSION_WAITING)}" else counted,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = {
                    exclusions.chooseWithUndo(scope, snackbar, t, exclusion.store, exclusion.title, exclusion.ingredientId, exclusion.ingredientName, excluded = false)
                }) { Text(t(AccountsMsg.TAKE_BACK)) }
            }
        }
    }
}

/**
 * One switch per kind of notification, kept on this device: the app's update and the weigh-in. Turning one on asks for
 * the system's permission where it needs asking; while a switch is on and the system does not let the app post, the card
 * says so, with the way to the system's settings, until the platform reports otherwise ([NotificationAccess.allowed]).
 */
@Composable
internal fun NotificationsCard(settings: NotificationSettings) {
    val t = LocalStrings.current
    val kinds = NotificationKind.entries
    var on by remember(kinds) { mutableStateOf(kinds.associateWith(settings.storage::notificationOn)) }
    val allowed by settings.access.allowed.collectAsState()
    SettingsCard(t(AccountsMsg.CARD_NOTIFICATIONS)) {
        Text(t(AccountsMsg.NOTIFICATIONS_INTRO), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!allowed && on.values.any { it }) {
            Text(t(AccountsMsg.NOTIFICATIONS_BLOCKED), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.warning)
            SecondaryButton(onClick = settings.access::openSettings) { Text(t(AccountsMsg.NOTIFICATIONS_OPEN_SETTINGS)) }
        }
        kinds.forEach { kind ->
            SwitchRow(t(kind.title), t(kind.hint), on.getValue(kind)) { checked ->
                settings.storage.saveNotificationOn(kind, checked)
                on = on + (kind to checked)
                if (checked && !allowed) settings.access.ask()
            }
        }
    }
}

/**
 * The switch for reading weight from Health Connect (Android only). Turning it on opens Health Connect's own screen for the
 * permission to read weight and, where the phone offers it, to read in the background (issue 513). The card then shows:
 * - nothing more, when both are given or the switch is off;
 * - that weighings are read only while the app is open, when weight is allowed but reading in the background is not given or
 *   not offered, with the way to Health Connect's settings where it can still be given;
 * - that Health Connect does not let the app read weight, when that is refused or taken back later, with the way to Health
 *   Connect's settings;
 * - that there is no Health Connect, where there is none; the switch then stays off.
 * Typing a weight works in every case.
 */
@Composable
internal fun HealthWeightCard(settings: HealthWeightSettings) {
    val t = LocalStrings.current
    val access by settings.source.access.collectAsState()
    val status = settings.status(access)
    val background by settings.source.background.collectAsState()
    SettingsCard(t(AccountsMsg.CARD_HEALTH_CONNECT)) {
        SwitchRow(
            t(AccountsMsg.HEALTH_WEIGHT_TITLE), t(AccountsMsg.HEALTH_WEIGHT_HINT), checked = status == HealthWeightStatus.On,
            enabled = status != HealthWeightStatus.Missing, onChange = settings::switchTo,
        )
        when (status) {
            HealthWeightStatus.Refused -> {
                Text(t(AccountsMsg.HEALTH_WEIGHT_REFUSED), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.warning)
                SecondaryButton(onClick = settings.source::openSettings) { Text(t(AccountsMsg.HEALTH_WEIGHT_OPEN_SETTINGS)) }
            }
            HealthWeightStatus.Missing -> Text(t(AccountsMsg.HEALTH_WEIGHT_MISSING), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.warning)
            HealthWeightStatus.On -> if (settings.readsOnlyWhileOpen(access, background)) {
                Text(t(AccountsMsg.HEALTH_WEIGHT_WHILE_OPEN), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.warning)
                if (background == HealthBackground.NotGiven) {
                    SecondaryButton(onClick = settings.source::openSettings) { Text(t(AccountsMsg.HEALTH_WEIGHT_OPEN_SETTINGS)) }
                }
            }
            HealthWeightStatus.Off -> Unit
        }
    }
}

/** A setting with an explanation and a switch; the whole row switches, so the label is as good a target as the switch itself. */
@Composable
private fun SwitchRow(title: String, hint: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.Related),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

/** One group of settings: a card with its title. */
@Composable
internal fun SettingsCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.InsideCard), verticalArrangement = Arrangement.spacedBy(Spacing.BetweenCards)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

/** The installed version and a manual "Check for updates". */
@Composable
private fun AppVersionSection(updater: UpdateInstaller) {
    val t = LocalStrings.current
    var checking by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var found by remember { mutableStateOf<AppUpdate?>(null) }
    val scope = rememberCoroutineScope()
    SettingsCard(t(AccountsMsg.CARD_APP)) {
        Text(t(AccountsMsg.VERSION, updater.currentVersion), style = MaterialTheme.typography.bodyMedium)
        SecondaryButton(enabled = !checking, onClick = {
            checking = true
            message = null
            scope.launch {
                runCatching { AppUpdates.check(updater.currentVersion) }
                    .onSuccess { if (it == null) message = t(AccountsMsg.LATEST_VERSION) else found = it }
                    .onFailure { message = updateCheckFailure(t, it) }
                checking = false
            }
        }) { Text(if (checking) t(AccountsMsg.CHECKING) else t(AccountsMsg.CHECK_UPDATES)) }
        message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
    found?.let { update ->
        UpdateDialog(update, updater.currentVersion, onUpdate = { updater.install(update); found = null }, onLater = { found = null })
    }
}
