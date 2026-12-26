package dev.tobins.mealplanner.app.tracking

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.api.TargetSuggestion
import dev.tobins.mealplanner.api.WeightLog
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.RefreshNotice
import dev.tobins.mealplanner.app.rememberFrontReturns
import dev.tobins.mealplanner.app.rememberScreenMemory
import dev.tobins.mealplanner.app.rememberToday
import dev.tobins.mealplanner.app.ui.AppCard
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.AppTextField
import dev.tobins.mealplanner.app.ui.BarAction
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.ErrorMessage
import dev.tobins.mealplanner.app.ui.FormatLocale
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.LoadingState
import dev.tobins.mealplanner.app.ui.PrimaryButton
import dev.tobins.mealplanner.app.ui.SectionHeader
import dev.tobins.mealplanner.app.ui.Spacing
import dev.tobins.mealplanner.app.ui.Typing
import dev.tobins.mealplanner.app.ui.appColors
import dev.tobins.mealplanner.app.ui.dayLabel
import dev.tobins.mealplanner.app.ui.formatAmount
import dev.tobins.mealplanner.app.ui.numeric
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

internal fun kg(value: Double, locale: FormatLocale): String = "${formatAmount((value * 10).roundToInt() / 10.0, locale)} kg"

/**
 * The Progress tab (issues 464 and 477): the trend weight with the chart and today's weighing, the week's kcal a day
 * against the target with the averages of its full days, and the advice on the calorie target, which leads to the targets.
 * The weighings follow, each with a way to remove it. [weighingsImported] counts the imports from Health Connect that added a
 * weighing (issue 506): the log is asked for again after each, so that it shows without a refresh by hand.
 */
@Composable
fun ProgressScreen(api: ApiClient, onOpenProfile: () -> Unit, onOpenServer: () -> Unit, weighingsImported: Int = 0) {
    val t = LocalStrings.current
    val today = rememberToday()
    val frontReturns = rememberFrontReturns()
    val scroll = rememberScrollState()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var weightText by remember { mutableStateOf("") }
    var dismissed by remember { mutableStateOf<TargetSuggestion?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val memory = rememberScreenMemory()
    val server = remember(api) { api.progressServer() }
    val latestStrings by rememberUpdatedState(t)
    // What the screen loads, sends and shows while that runs or fails is the state's; the composable draws it.
    val state = remember(server, memory, today) {
        ProgressState(
            server, scope, memory, today, { latestStrings },
            say = { snackbar.showSnackbar(it) },
            offerUndo = {
                snackbar.currentSnackbarData?.dismiss()
                snackbar.showSnackbar(it, latestStrings(CommonMsg.UNDO), duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed
            },
        )
    }

    LaunchedEffect(state, state.reloads, frontReturns, weighingsImported) {
        coroutineScope {
            launch { state.refreshWeek() }
            state.refresh()
        }
    }

    Scaffold(
        // The line has a place of its own: the content ends above it, and snackbars show above it.
        bottomBar = {
            Column {
                RefreshNotice(state.loaded) { state.reload() }
                RefreshNotice(state.loadedWeek) { state.reload() }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = Spacing.ScreenEdge, end = Spacing.Tight, top = 20.dp, bottom = Spacing.BetweenCards), verticalAlignment = Alignment.Top) {
                Text(t(TrackingMsg.TAB_PROGRESS), Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                BarAction(AppIcons.Person, t(CommonMsg.PROFILE_AND_TARGETS), onOpenProfile)
                BarAction(AppIcons.Settings, t(CommonMsg.SETTINGS), onOpenServer)
            }
            when (val current = state.log) {
                Load.Loading -> LoadingState()
                is Load.Failed -> ErrorMessage(t(TrackingMsg.WEIGHT_LOAD_FAILED), current) { state.reload() }
                is Load.Ready -> {
                    val log = current.value
                    Column(
                        Modifier.fillMaxSize().verticalScroll(scroll).padding(start = Spacing.ScreenEdge, end = Spacing.ScreenEdge, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(Spacing.BetweenCards),
                    ) {
                        WeightCard(
                            log,
                            weightText,
                            { weightText = it },
                            keptNote = state.keptProfileWeight,
                            onOpenProfile,
                        ) { kg ->
                            state.saveWeight(today, kg)
                            weightText = ""
                            // The number pad would stay up over the tab bar once the weigh-in is saved.
                            focus.clearFocus()
                            keyboard?.hide()
                        }
                        WeekCard(state.week) { state.reload() }
                        // The way up to the lowest target advised comes before a suggestion, which is for older apps then.
                        val offered = log.toMinimum ?: log.suggestion
                        TargetCard(
                            offered?.takeIf { it != dismissed },
                            advice = TargetAdviceText.of(log, (state.week as? Load.Ready)?.value?.kcalTarget, t),
                            onAccept = { state.accept(it) },
                            onDismiss = { dismissed = offered },
                            onOpenProfile = onOpenProfile,
                        )
                        if (log.entries.isNotEmpty()) SectionHeader(t(TrackingMsg.WEIGHINGS))
                        for (entry in log.entries.asReversed().take(30)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                // The day above the reading: side by side the day was squeezed to one word a line at large fonts.
                                Column(Modifier.weight(1f)) {
                                    Text(dayLabel(entry.date, t.locale))
                                    Text(t(TrackingMsg.WEIGHING_ROW, kg(entry.kg, t.locale), kg(entry.trendKg, t.locale)), style = MaterialTheme.typography.bodyMedium.numeric())
                                }
                                TextButton(onClick = { state.remove(entry) }) { Text(t(CommonMsg.REMOVE)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A card's small title: 13, semibold, muted. */
@Composable
internal fun cardLabel() = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** The small print of a card: 12, muted. */
@Composable
internal fun smallPrint() = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

/**
 * The trend weight and what it does per week, the chart of weigh-ins and trend, and today's weighing. Without a weigh-in
 * the card says how to start, and after the only one was removed, why the profile keeps its weight.
 */
@Composable
private fun WeightCard(
    log: WeightLog,
    weightText: String,
    onWeightText: (String) -> Unit,
    keptNote: Boolean,
    onOpenProfile: () -> Unit,
    onSave: (Double) -> Unit,
) {
    val t = LocalStrings.current
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.InsideCard), verticalArrangement = Arrangement.spacedBy(Spacing.BetweenCards)) {
            val last = log.entries.lastOrNull()
            if (last == null) {
                if (keptNote) KeptWeightNote(onOpenProfile)
                Text(t(TrackingMsg.WEIGH_HINT), style = smallPrint())
            } else {
                TrendRow(log, last.trendKg)
                if (log.entries.size >= 2) WeightChart(log.entries)
                if (log.kgPerWeek == null) Text(t(TrackingMsg.RATE_LATER), style = smallPrint())
            }
            HorizontalDivider(color = MaterialTheme.appColors.divider)
            val value = weightText.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it in 30.0..300.0 }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Spacing.Related)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(t(TrackingMsg.TODAYS_WEIGHT), style = cardLabel())
                    AppTextField(
                        weightText, onWeightText,
                        placeholder = last?.let { { Text(formatAmount(it.kg, t.locale)) } },
                        singleLine = true,
                        onCard = true,
                        keyboardOptions = Typing.Plain.copy(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
                }
                PrimaryButton(enabled = value != null, onClick = { onSave(value!!) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(t(CommonMsg.SAVE)) }
            }
        }
    }
}

/**
 * What the weight loses a week: as the target's card has it once that was measured, so that the two say the same, and else by
 * the last two weeks of weighings. A server from before issue 800 has it in the older field alone.
 */
private val WeightLog.kgPerWeek: Double? get() = basis?.lossKgPerWeek ?: lossKgPerWeek ?: actualKgPerWeek

/** "Trend weight" and its number on the left, what the trend does a week on the right. */
@Composable
private fun TrendRow(log: WeightLog, trendKg: Double) {
    val t = LocalStrings.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.SpaceBetween) {
        // The number keeps its line and what the trend does a week gives way, which wraps at a large font.
        Column {
            Text(t(TrackingMsg.TREND_WEIGHT), style = cardLabel())
            Text(
                kg(trendKg, t.locale),
                style = MaterialTheme.typography.headlineMedium.copy(fontSize = 40.sp, lineHeight = 44.sp, fontWeight = FontWeight.Bold).numeric(),
                maxLines = 1,
                softWrap = false,
            )
        }
        log.kgPerWeek?.let { rate ->
            val amount = formatAmount(abs((rate * 100).roundToInt() / 100.0), t.locale)
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = MaterialTheme.appColors.greenText)) {
                        append(t(if (rate >= 0) TrackingMsg.RATE_DOWN else TrackingMsg.RATE_UP, amount))
                    }
                    append(t(TrackingMsg.A_WEEK))
                    append("\n")
                    append(t(TrackingMsg.RATE_OVER, log.basis?.weeks ?: 2))
                },
                Modifier.weight(1f).padding(start = Spacing.Related),
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant).numeric(),
                textAlign = TextAlign.End,
            )
        }
    }
}

/**
 * Said after the only weigh-in was removed: what the profile weighs stays, as what it was before the first
 * weigh-in is not stored. The way to the profile is next to it, for a weigh-in that was a typing mistake.
 */
@Composable
internal fun KeptWeightNote(onOpenProfile: () -> Unit) {
    val t = LocalStrings.current
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.InsideCard), verticalArrangement = Arrangement.spacedBy(Spacing.Related)) {
            Text(t(TrackingMsg.WEIGHT_KEPT))
            TextButton(onClick = onOpenProfile) { Text(t(CommonMsg.OPEN_PROFILE)) }
        }
    }
}

/**
 * The [advice] on the calorie target and the way to the targets, or to the profile when there is none. A [suggestion] that is still open comes with the button
 * that takes it and one that puts it aside; after that its sentence stays, as it is still true.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TargetCard(
    suggestion: TargetSuggestion?,
    advice: TargetAdviceText,
    onAccept: (TargetSuggestion) -> Unit,
    onDismiss: () -> Unit,
    onOpenProfile: () -> Unit,
) {
    val t = LocalStrings.current
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(Spacing.InsideCard), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(t(TrackingMsg.TARGET_TITLE), style = cardLabel())
            Text(
                buildAnnotatedString {
                    append(advice.text)
                    advice.keep?.let {
                        append(" ")
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(it) }
                    }
                },
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
            )
            if (suggestion != null) {
                // "Not now" goes below the other button where the two have no room: broken over two lines it reads badly.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Spacing.Related), itemVerticalAlignment = Alignment.CenterVertically) {
                    PrimaryButton(onClick = { onAccept(suggestion) }) { Text(t(TrackingMsg.USE_KCAL, suggestion.suggestedKcal)) }
                    TextButton(onClick = onDismiss) { Text(t(TrackingMsg.NOT_NOW)) }
                }
            }
            Box(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onOpenProfile), contentAlignment = Alignment.CenterStart) {
                Text(
                    t(advice.link),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold, color = MaterialTheme.appColors.greenText),
                )
            }
        }
    }
}
