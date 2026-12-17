package dev.tobins.mealplanner.app.recipes

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Checkbox
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.app.ui.Typing
import dev.tobins.mealplanner.app.ui.appColors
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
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
    val result = showSnackbar(addedText(t, message, unlinked), actionLabel = t(CommonMsg.UNDO), duration = duration)
    if (result == SnackbarResult.ActionPerformed) onUndo()
}

/** That recipes were added ([message]) and, when ingredients of them are not linked to a food yet, how many ([unlinked]). */
internal fun addedText(t: Strings, message: String, unlinked: Int): String =
    if (unlinked > 0) "$message. " + t.plural(CommonPlural.INGREDIENTS_TO_LINK, unlinked) + "." else message

/**
 * Where the bank's recipes come from and when they were synced, with the sync's failure when there was one, and "Sync" beside
 * it. Tapping the line sets where they come from ([onEdit], the cooking-site dialog).
 */
@Composable
private fun BankSource(status: CookingSyncStatus?, syncing: Boolean, onSync: () -> Unit, onEdit: () -> Unit) {
    val t = LocalStrings.current
    val text = when {
        status == null -> null
        status.siteChoice() == SiteChoice.NONE && status.syncedAt == null -> t.onWeb(RecipesMsg.SYNC_NONE, RecipesMsg.SYNC_NONE_BROWSER)
        status.syncedAt == null -> t(RecipesMsg.BANK_NOT_SYNCED)
        status.shared -> t(RecipesMsg.BANK_FROM_SERVER, instantLabel(status.syncedAt!!, t))
        else -> t(RecipesMsg.BANK_FROM_OWN, instantLabel(status.syncedAt!!, t))
    }
    val line: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier.heightIn(min = 44.dp).then(if (text != null) Modifier.clickable(onClick = onEdit) else Modifier), contentAlignment = Alignment.CenterStart) {
            text?.let { Text(it, style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp, lineHeight = 18.sp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
    val button: @Composable () -> Unit = {
        SecondaryButton(onClick = onSync, enabled = !syncing, modifier = Modifier.semantics { contentDescription = t(if (syncing) RecipesMsg.SYNCING else RecipesMsg.SYNC) }) {
            Text(t(RecipesMsg.SYNC_NOW), fontWeight = FontWeight.SemiBold)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.Tight)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Where the line would get too little room beside the button (a small phone, a large font, the longer Dutch word),
            // the button goes under it.
            if (maxWidth / LocalDensity.current.fontScale < 320.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.Tight)) {
                    line(Modifier.fillMaxWidth())
                    button()
                }
            } else {
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    line(Modifier.weight(1f))
                    button()
                }
            }
        }
        status?.error?.let { ErrorBanner(t(RecipesMsg.LAST_SYNC_FAILED), it) }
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
                keyboardOptions = Typing.Plain,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        RadioOption(t(RecipesMsg.SITE_NONE), t(RecipesMsg.SITE_NONE_EXPLAIN), selected = choice == SiteChoice.NONE) { onChoice(SiteChoice.NONE) }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}

/**
 * The Recipes tab's part "Bank" (issue 533): where its recipes come from with "Sync", the tab's search ([query], issue 581),
 * the sections of the cooking site to look at one of ([section], empty for all), and a row per recipe in that section that
 * matches the search, with "Add", which becomes "Added", under the tab's [header]. A row opens the recipe read-only ([onOpen]);
 * holding it starts selecting several ([selection]) to add in one step.
 */
@Composable
internal fun BankPart(
    state: RecipeBankState,
    listState: LazyListState,
    selection: Selection,
    header: @Composable () -> Unit,
    query: String,
    onQuery: (String) -> Unit,
    section: String,
    onSection: (String) -> Unit,
    onOpen: (Long) -> Unit,
) {
    val t = LocalStrings.current
    var editingRepo by rememberSaveable { mutableStateOf(false) }
    if (editingRepo) {
        CookingRepoDialog(
            status = state.syncStatus,
            onDismiss = { editingRepo = false },
            onSave = { setting -> state.saveRepo(setting) { editingRepo = false } },
        )
    }
    // Until the bank is there, no list: one with only the spinner in it would lose the place it was left at (a re-created
    // activity restores it before the rows come).
    if (state.bank == Load.Loading) {
        Column(Modifier.fillMaxSize().padding(horizontal = Spacing.ScreenEdge), verticalArrangement = Arrangement.spacedBy(Spacing.BetweenCards)) {
            header()
            BankSource(state.syncStatus, state.syncing, onSync = state::sync, onEdit = { editingRepo = true })
            LoadingState(Modifier.heightIn(min = 200.dp))
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(start = Spacing.ScreenEdge, end = Spacing.ScreenEdge, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.BetweenCards),
    ) {
        item(key = "header") { header() }
        item(key = "source") { BankSource(state.syncStatus, state.syncing, onSync = state::sync, onEdit = { editingRepo = true }) }
        when (val current = state.bank) {
            Load.Loading -> Unit
            is Load.Failed -> item(key = "failed") { ErrorMessage(t(RecipesMsg.RECIPES_LOAD_FAILED), current) { state.reload() } }
            is Load.Ready -> if (current.value.isEmpty()) {
                item(key = "empty") { Notice(t(RecipesMsg.BANK_EMPTY)) }
            } else {
                item(key = "search") { RecipeSearchField(query, onQuery) }
                val sections = bankSections(current.value)
                if (sections.size > 1) {
                    item(key = "sections") {
                        // One row to slide sideways: sixteen sections wrapped would be half the screen. It runs to the screen's
                        // edges, so that a chip is cut by the edge of the screen, which says there is more, and not short of it.
                        Row(
                            Modifier.bleed(Spacing.ScreenEdge).horizontalScroll(rememberScrollState()).padding(horizontal = Spacing.ScreenEdge),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.Related),
                        ) {
                            FilterChip(selected = section.isEmpty(), onClick = { onSection("") }, label = { Text(t(RecipesMsg.BANK_ALL_SECTIONS)) })
                            sections.forEach { name ->
                                FilterChip(selected = section == name, onClick = { onSection(name) }, label = { Text(name) })
                            }
                        }
                    }
                }
                item(key = "rows") {
                    val shown = state.shown(section.ifEmpty { null }, query)
                    RowsCard(footer = state.footer(section.ifEmpty { null }, query)) {
                        shown.forEach { recipe ->
                            val selecting = selection.selecting
                            val added = state.isAdded(recipe)
                            BankRow(
                                recipe,
                                added = added,
                                enabled = !state.acting,
                                selected = if (selecting && !added) selection.contains(recipe.id) else null,
                                onClick = { if (selecting && !added) selection.toggle(recipe.id) else onOpen(recipe.id) },
                                onLongClick = { if (!selecting && !added) selection.start(recipe.id) },
                                onAdd = { state.add(listOf(recipe)) },
                            )
                            HorizontalDivider(color = MaterialTheme.appColors.rowDivider)
                        }
                    }
                }
            }
        }
    }
}

/** Widens what it modifies by [edge] on both sides: a row that slides sideways under the list's padding to the screen's edges. */
private fun Modifier.bleed(edge: Dp): Modifier = layout { measurable, constraints ->
    val extra = edge.roundToPx() * 2
    val placeable = measurable.measure(constraints.copy(minWidth = constraints.minWidth + extra, maxWidth = constraints.maxWidth + extra))
    layout(placeable.width - extra, placeable.height) { placeable.place(-extra / 2, 0) }
}

/**
 * A recipe of the bank: its name, its numbers or how many of its ingredients are to link once added, and "Add", which is
 * "Added" on soft green once it is. [selected] is a checkbox in front while selecting several, in place of the button.
 */
@Composable
private fun BankRow(
    recipe: RecipeSummary,
    added: Boolean,
    enabled: Boolean,
    selected: Boolean?,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onAdd: () -> Unit,
) {
    val t = LocalStrings.current
    val colors = MaterialTheme.appColors
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = t(RecipesMsg.SELECT_RECIPES))
            .padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(Spacing.BetweenCards),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selected != null) Checkbox(checked = selected, onCheckedChange = null)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                recipe.title,
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, lineHeight = 19.sp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(recipe.bankFacts(t), style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, fontWeight = FontWeight.Normal), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (selected == null) {
            val shape = MaterialTheme.shapes.small
            if (added) {
                Box(Modifier.heightIn(min = 44.dp).widthIn(min = 84.dp).background(colors.softGreen, shape).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                    Text(t(RecipesMsg.ADDED), style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold), color = colors.onSoftGreen)
                }
            } else {
                SecondaryButton(
                    onClick = onAdd,
                    enabled = enabled,
                    modifier = Modifier.widthIn(min = 84.dp).semantics { contentDescription = t(RecipesMsg.ADD_RECIPE, recipe.title) },
                ) { Text(t(CommonMsg.ADD), fontWeight = FontWeight.Bold) }
            }
        }
    }
}

/** The bank's [BankVoice] as snackbars: "Undo" is on the one that announces an adding. */
internal class BankSnackbarVoice(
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
