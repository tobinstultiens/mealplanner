package dev.tobins.mealplanner.app.recipes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.tobins.mealplanner.api.CookingRepoSetting
import dev.tobins.mealplanner.api.CookingSyncStatus
import dev.tobins.mealplanner.api.RecipeSummary
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.BackHandler
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.RefreshNotice
import dev.tobins.mealplanner.app.Strings
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.RadioButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import dev.tobins.mealplanner.app.rememberFrontReturns
import dev.tobins.mealplanner.app.rememberScreenMemory
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.BarAction
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.CommonPlural
import dev.tobins.mealplanner.app.ui.ErrorBanner
import dev.tobins.mealplanner.app.ui.ErrorMessage
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.LoadingState
import dev.tobins.mealplanner.app.ui.MenuAction
import dev.tobins.mealplanner.app.ui.OverflowMenu
import dev.tobins.mealplanner.app.ui.Spacing
import dev.tobins.mealplanner.app.ui.SubScreen
import dev.tobins.mealplanner.app.ui.changeFailureSentence
import dev.tobins.mealplanner.app.ui.failedFrom
import dev.tobins.mealplanner.app.ui.instantLabel
import kotlinx.coroutines.launch
import dev.tobins.mealplanner.app.ui.AppTextField
import dev.tobins.mealplanner.app.ui.SecondaryButton

/**
 * The bank as a screen that only offers it (the Recipes tab, the recipe picker) knows it ([BankOfferedState]): null until
 * the recipes are known, and for good on a server from before the bank, which then gets no "Browse the bank". A failed
 * fetch keeps what was there. [refetchOn] fetches again when it changes.
 */
@Composable
internal fun rememberBankOffered(api: ApiClient, refetchOn: Any? = null): List<RecipeSummary>? {
    val memory = rememberScreenMemory()
    val state = remember(api, memory) { BankOfferedState(api.recipeBankServer(), memory) }
    LaunchedEffect(state, refetchOn) { state.fetch() }
    return state.offered
}

/** Where the bank comes from, as the cooking-site dialog offers it. */
internal enum class SiteChoice { SERVER, OWN, NONE }

/** The choice in use. A server from before the server's site was everyone's (issue 208) says nothing of [CookingSyncStatus.shared]: its site is the account's own. */
internal fun CookingSyncStatus.siteChoice(): SiteChoice = when {
    shared -> SiteChoice.SERVER
    repoUrl != null -> SiteChoice.OWN
    else -> SiteChoice.NONE
}

/**
 * What the server is sent for [choice], with the address [url] of a repository of the account's own. "None" is said
 * as such only to a server that offers its site ([serverSite]): to any other, no URL means none already, and one from
 * before issue 208 refuses a field it does not know.
 */
internal fun siteSetting(choice: SiteChoice, url: String, serverSite: Boolean): CookingRepoSetting = when (choice) {
    SiteChoice.OWN -> CookingRepoSetting(url.trim())
    SiteChoice.SERVER -> CookingRepoSetting(null)
    SiteChoice.NONE -> CookingRepoSetting(null, noSite = serverSite)
}

/**
 * Tells that recipes were added, with "Undo" and, when ingredients of them are not linked to a food yet, how many (the
 * editor links them), for [duration]. Runs [onUndo] when "Undo" is tapped. Returns when the snackbar is gone.
 */
internal suspend fun SnackbarHostState.announceAdded(
    t: Strings,
    message: String,
    unlinked: Int,
    duration: SnackbarDuration = SnackbarDuration.Long,
    onUndo: suspend () -> Unit,
) {
    val text = if (unlinked > 0) "$message. " + t.plural(CommonPlural.INGREDIENTS_TO_LINK, unlinked) + "." else message
    val result = showSnackbar(text, actionLabel = t(CommonMsg.UNDO), duration = duration)
    if (result == SnackbarResult.ActionPerformed) onUndo()
}

/**
 * The cooking-site line with the time of the last sync and the repository, with the sync's failure when
 * there was one. It is about the bank, which is what a sync fills; tapping it sets the repository.
 */
@Composable
internal fun SyncLine(status: CookingSyncStatus, onEdit: () -> Unit) {
    val t = LocalStrings.current
    val text = when {
        status.siteChoice() == SiteChoice.NONE && status.syncedAt == null -> t.onWeb(RecipesMsg.SYNC_NONE, RecipesMsg.SYNC_NONE_BROWSER)
        status.syncedAt == null -> t(RecipesMsg.SYNC_NOT_YET)
        status.shared -> t(RecipesMsg.SYNC_SERVER_AT, instantLabel(status.syncedAt!!, t))
        else -> t(RecipesMsg.SYNC_AT, instantLabel(status.syncedAt!!, t))
    }
    Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(onClick = onEdit).padding(horizontal = Spacing.ScreenEdge), verticalArrangement = Arrangement.Center) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        status.error?.let { ErrorBanner(t(RecipesMsg.LAST_SYNC_FAILED), it) }
    }
}

/**
 * Chooses where the account's bank comes from (Hugo recipes): the server's cooking site, when it offers one, a git
 * repository of the account's own, or none. Starts on the choice in [status], the one in use.
 */
@Composable
internal fun CookingRepoDialog(status: CookingSyncStatus?, onDismiss: () -> Unit, onSave: suspend (CookingRepoSetting) -> Unit) {
    val t = LocalStrings.current
    val serverSite = status?.serverSite == true
    var choice by remember { mutableStateOf(status?.siteChoice() ?: SiteChoice.NONE) }
    var url by remember { mutableStateOf(status?.repoUrl?.takeIf { choice == SiteChoice.OWN }.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun save() {
        saving = true
        scope.launch {
            runCatching { onSave(siteSetting(choice, url, serverSite)) }.onFailure { error = changeFailureSentence(failedFrom(it)) }
            saving = false
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t(RecipesMsg.COOKING_SITE)) },
        text = {
            CookingSiteChoices(
                serverSite = serverSite || choice == SiteChoice.SERVER, serverUrl = status?.serverRepoUrl,
                choice = choice, onChoice = { choice = it; error = null },
                url = url, onUrl = { url = it; error = null },
                error = error,
            )
        },
        confirmButton = {
            TextButton(enabled = !saving && (choice != SiteChoice.OWN || url.isNotBlank()), onClick = ::save) {
                Text(if (saving && choice != SiteChoice.NONE) t(RecipesMsg.IMPORTING) else t(CommonMsg.SAVE))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t(CommonMsg.CANCEL)) } },
    )
}

/**
 * The cooking-site dialog's body: the server's site (named by its address [serverUrl]) when it offers one ([serverSite]),
 * a repository of the account's own with the field for its address under it, and none.
 */
@Composable
internal fun CookingSiteChoices(
    serverSite: Boolean,
    serverUrl: String?,
    choice: SiteChoice,
    onChoice: (SiteChoice) -> Unit,
    url: String,
    onUrl: (String) -> Unit,
    error: String?,
) {
    val t = LocalStrings.current
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Spacing.Related)) {
        Text(t(RecipesMsg.COOKING_SITE_CHOOSE))
        if (serverSite) RadioOption(t(RecipesMsg.SITE_OF_SERVER), serverUrl, selected = choice == SiteChoice.SERVER) { onChoice(SiteChoice.SERVER) }
        RadioOption(t(RecipesMsg.SITE_OWN), t(RecipesMsg.COOKING_SITE_EXPLAIN), selected = choice == SiteChoice.OWN) { onChoice(SiteChoice.OWN) }
        if (choice == SiteChoice.OWN) {
            AppTextField(
                url, onUrl,
                label = { Text(t(RecipesMsg.REPO_URL)) },
                placeholder = { Text(t(RecipesMsg.REPO_URL_EXAMPLE)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        RadioOption(t(RecipesMsg.SITE_NONE), t(RecipesMsg.SITE_NONE_EXPLAIN), selected = choice == SiteChoice.NONE) { onChoice(SiteChoice.NONE) }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}

/**
 * The recipe bank: the recipes of the cooking site that are not in my recipes yet, to search, filter by
 * section and add from, one at a time with the button on a row or several with a selection. A row opens
 * the recipe read-only. The cooking-site line, with its sync and repository, is here because it is about the bank.
 */
@Composable
fun RecipeBankScreen(api: ApiClient, onBack: () -> Unit, onOpen: (Long) -> Unit) {
    val t = LocalStrings.current
    val frontReturns = rememberFrontReturns()
    val listState = rememberLazyListState()
    var query by rememberSaveable { mutableStateOf("") }
    // The section being looked at; empty for all of them.
    var section by rememberSaveable { mutableStateOf("") }
    val selection = rememberSaveable(saver = Selection.Saver) { Selection() }
    var editingRepo by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val memory = rememberScreenMemory()
    val server = remember(api) { api.recipeBankServer() }
    val latestStrings by rememberUpdatedState(t)
    // What the screen loads, sends and shows while that runs or fails is the state's; the composable draws it.
    val state = remember(server, memory) {
        RecipeBankState(server, scope, memory, { latestStrings }, BankSnackbarVoice(snackbar) { latestStrings }, onAdded = selection::stop)
    }
    val loaded = state.loaded

    LaunchedEffect(state, state.reloads, frontReturns) { state.refresh() }

    // Back leaves selecting first, and only then the screen (whose own handler is in App).
    BackHandler(enabled = selection.selecting, onBack = selection::stop)
    SubScreen(
        title = if (selection.selecting) t(RecipesMsg.SELECT_RECIPES) else t(RecipesMsg.BANK_TITLE),
        onBack = { if (selection.selecting) selection.stop() else onBack() },
        snackbar = snackbar,
        notice = {
            Column {
                val shown = ((state.bank as? Load.Ready)?.value).orEmpty().let { bankShown(it, section.ifEmpty { null }, query) }
                if (selection.selecting) {
                    SelectionBar(
                        count = selection.ids.orEmpty().size,
                        onSelectAll = { selection.selectAll(shown.map { it.id }) },
                        aboveSystemBar = false,
                    ) {
                        SelectionAction(t(RecipesMsg.ADD_TO_MY_RECIPES), enabled = !state.acting && selection.ids.orEmpty().isNotEmpty()) {
                            state.add(((state.bank as? Load.Ready)?.value).orEmpty().filter { selection.contains(it.id) })
                        }
                    }
                }
                RefreshNotice(loaded, aboveSystemBar = true) { state.reload() }
            }
        },
        actions = {
            BarAction(
                AppIcons.Sync,
                if (state.syncing) t(RecipesMsg.SYNCING) else t(RecipesMsg.SYNC),
                busy = state.syncing,
                onClick = state::sync,
            )
            OverflowMenu(MenuAction(AppIcons.Check, t(RecipesMsg.SELECT_RECIPES)) { selection.start() })
        },
    ) { padding ->
        val bank = (state.bank as? Load.Ready)?.value.orEmpty()
        val sections = bankSections(bank)
        // The header scrolls with the rows, so that a short screen (landscape, a large font) is not taken up by it.
        val header: @Composable () -> Unit = {
            Column {
                AppTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(t(RecipesMsg.SEARCH_RECIPES)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.ScreenEdge),
                )
                if (sections.size > 1) {
                    // One row to slide sideways: sixteen sections wrapped would be half the screen.
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.ScreenEdge),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.Related),
                    ) {
                        FilterChip(selected = section.isEmpty(), onClick = { section = "" }, label = { Text(t(RecipesMsg.BANK_ALL_SECTIONS)) })
                        sections.forEach { name ->
                            FilterChip(selected = section == name, onClick = { section = name }, label = { Text(name) })
                        }
                    }
                }
                state.syncStatus?.let { SyncLine(it, onEdit = { editingRepo = true }) }
            }
        }
        if (editingRepo) {
            CookingRepoDialog(
                status = state.syncStatus,
                onDismiss = { editingRepo = false },
                onSave = { setting -> state.saveRepo(setting) { editingRepo = false } },
            )
        }
        when (val current = state.bank) {
            Load.Loading -> Column(Modifier.padding(padding).fillMaxSize()) { header(); LoadingState() }
            is Load.Failed -> Column(Modifier.padding(padding).fillMaxSize()) {
                header()
                ErrorMessage(t(RecipesMsg.RECIPES_LOAD_FAILED), current) { state.reload() }
            }
            is Load.Ready -> {
                val shown = bankShown(current.value, section.ifEmpty { null }, query)
                LazyColumn(Modifier.padding(padding).fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = Spacing.ScreenEdge)) {
                    item(key = "header") { header() }
                    if (current.value.isEmpty()) {
                        item(key = "empty") { Text(t(RecipesMsg.BANK_EMPTY), Modifier.padding(Spacing.ScreenEdge)) }
                    } else if (shown.isEmpty()) {
                        item(key = "none") { Text(t(RecipesMsg.NO_RECIPES_MATCH), Modifier.padding(Spacing.ScreenEdge)) }
                    }
                    items(shown, key = { it.id }) { recipe ->
                        val selecting = selection.selecting
                        RecipeRow(
                            recipe,
                            onClick = { if (selecting) selection.toggle(recipe.id) else onOpen(recipe.id) },
                            onLongClick = { if (!selecting) selection.start(recipe.id) },
                            selected = if (selecting) selection.contains(recipe.id) else null,
                            action = if (selecting) null else ({
                                SecondaryButton(
                                    onClick = { state.add(listOf(recipe)) },
                                    enabled = !state.acting,
                                    modifier = Modifier.semantics { contentDescription = t(RecipesMsg.ADD_RECIPE, recipe.title) },
                                ) { Text(t(CommonMsg.ADD)) }
                            }),
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

/** The bank's [BankVoice] as snackbars: "Undo" is on the one that announces an adding. */
private class BankSnackbarVoice(
    private val snackbar: SnackbarHostState,
    private val strings: () -> Strings,
) : BankVoice {
    override suspend fun say(sentence: String) {
        snackbar.showSnackbar(sentence)
    }

    override suspend fun announceAdded(message: String, unlinked: Int): Boolean {
        var tapped = false
        snackbar.announceAdded(strings(), message, unlinked) { tapped = true }
        return tapped
    }
}

/** One of a set of choices: a radio button with its [label] and, under it, a [detail]. The whole row is the target. */
@Composable
private fun RadioOption(label: String, detail: String?, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, onClick = onSelect, role = Role.RadioButton).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = Spacing.Related)) {
            Text(label)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
