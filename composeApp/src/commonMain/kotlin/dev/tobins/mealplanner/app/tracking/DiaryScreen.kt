package dev.tobins.mealplanner.app.tracking

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FabPosition
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.api.DiaryDay
import dev.tobins.mealplanner.api.DiaryEntry
import dev.tobins.mealplanner.api.DiaryGroup
import dev.tobins.mealplanner.api.Ingredient
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.AppMsg
import dev.tobins.mealplanner.app.BackHandler
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.RefreshNotice
import dev.tobins.mealplanner.app.ingredients.FoodSource
import dev.tobins.mealplanner.app.ingredients.NewFoodScreen
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.rememberFrontReturns
import dev.tobins.mealplanner.app.rememberScreenMemory
import dev.tobins.mealplanner.app.ClockCheck
import dev.tobins.mealplanner.app.rememberAppFront
import dev.tobins.mealplanner.app.rememberToday
import dev.tobins.mealplanner.app.ui.AppCard
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.AppTextField
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.ErrorMessage
import dev.tobins.mealplanner.app.ui.Load
import dev.tobins.mealplanner.app.ui.LoadingState
import dev.tobins.mealplanner.app.ui.Typing
import dev.tobins.mealplanner.app.ui.UndoBar
import dev.tobins.mealplanner.app.ui.appColors
import dev.tobins.mealplanner.app.ui.dayLabel
import dev.tobins.mealplanner.app.ui.formatAmount
import dev.tobins.mealplanner.app.ui.hairlineShadow
import dev.tobins.mealplanner.app.ui.numeric
import dev.tobins.mealplanner.app.ui.rememberChangeQueue
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.tobins.mealplanner.app.ingredients.BarcodeScanner
import dev.tobins.mealplanner.app.ingredients.ScanResult
import dev.tobins.mealplanner.app.ingredients.rememberBarcodeScanner
import kotlinx.serialization.json.Json

/**
 * The app's home (issue 466): what is left of the day's kcal and how far its bars have come, and what was eaten when,
 * on a timeline of the groups it was logged in, as `docs/design/redesign/Main.dc.html` draws it. A strip of the week's
 * days chooses the day; a tap on an entry changes its amount or time, or removes it; "Log food" stays where it is
 * wherever the day is scrolled to. Under the timeline are the week's picks with a serving left ([PicksBlock], issue 473):
 * [onOpenRecipe] opens the recipe of one, [onOpenRecipes] the Recipes tab.
 */
@Composable
internal fun DiaryScreen(
    api: ApiClient,
    onOpenRecipe: (Long) -> Unit,
    onOpenRecipes: () -> Unit,
    /** What a scan opened from the icon's shortcut logged (issue 526): the diary shows its bar with "Undo" as for its own scanner, and calls [onScannedTaken]. */
    scanned: ScannerState.Logged? = null,
    onScannedTaken: () -> Unit = {},
) = DiaryScreen(api, onOpenRecipe, onOpenRecipes, rememberBarcodeScanner(), scanned, onScannedTaken)

/**
 * [DiaryScreen] with the [scanner] given, which a test gives as a fake camera. Where there is one, a round button beside
 * "Log food" opens the scanner in one press (issue 523, [ScannerScreen]): what it logs shows on the day with "Undo"; closed
 * with foods waiting, or for a barcode the account has no food of, it opens Log food with them picked, in the new-food form
 * for that barcode.
 */
@Composable
internal fun DiaryScreen(api: ApiClient, onOpenRecipe: (Long) -> Unit, onOpenRecipes: () -> Unit, scanner: BarcodeScanner?, scanned: ScannerState.Logged? = null, onScannedTaken: () -> Unit = {}) {
    val t = LocalStrings.current
    val now = rememberToday()
    val frontReturns = rememberFrontReturns()
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val memory = rememberScreenMemory()
    val server = remember(api) { api.diaryServer() }
    // What the screen loads, sends and shows while that runs or fails is the state's; the composable draws it. The state
    // keeps the day shown for a re-created activity. The changes outlive the screen: one made just before leaving or a
    // turn of the phone is sent all the same (issue 433).
    val changes = rememberChangeQueue("diary")
    fun newState(place: DiaryState.Place) = DiaryState(server, scope, changes, memory, { snackbar.showSnackbar(it) }, place)
    val state = rememberSaveable(server, changes, memory, saver = DiaryState.saver(::newState)) { newState(DiaryState.start(now)) }
    // The log-food screen, open over the day: kept over a re-created activity, with what the scanner handed on to it.
    var logging by rememberSaveable { mutableStateOf(false) }
    var logStart by rememberSaveable { mutableStateOf<String?>(null) }
    // The scanner, open over the day (issue 523).
    var scanning by rememberSaveable { mutableStateOf(false) }
    fun logFrom(start: LogFoodState.Place?) {
        scanning = false
        logStart = start?.let { Json.encodeToString(LogFoodState.Place.serializer(), it) }
        logging = true
    }
    // The food whose form is open to change it ("Edit food" in an entry's sheet): kept over a re-created activity.
    var editFood by rememberSaveable { mutableStateOf<Long?>(null) }
    // The meal whose menu is open, the entry or meal being moved or copied, and the meal being saved as a combo (issue 524).
    var menuFor by remember { mutableStateOf<DiaryGroup?>(null) }
    var movingEntry by remember { mutableStateOf<DiaryEntry?>(null) }
    var copyingMeal by remember { mutableStateOf<DiaryGroup?>(null) }
    var naming by remember { mutableStateOf<DiaryGroup?>(null) }

    LaunchedEffect(scanned) {
        scanned?.let { state.scanned(it.date, DiaryState.JustLogged(it.label, it.kcal, it.entryIds)); onScannedTaken() }
    }
    LaunchedEffect(now) {
        if (state.followToday(now)) scroll.scrollTo(0)
    }
    LaunchedEffect(state, state.loaded, state.reloads, frontReturns) { state.refresh() }
    LaunchedEffect(state, state.week, state.reloads, frontReturns) { state.refreshWeek() }
    LaunchedEffect(state, state.picksLoaded, state.reloads, frontReturns) { state.refreshPicks() }
    LaunchedEffect(state, state.date, state.today, state.hour, state.reloads, frontReturns) { state.refreshUsual() }
    // The turn of an hour while the diary stays open: the clock is read every ClockCheck while the app is in front (nothing
    // is sent), and only a new hour asks the server again, through the key above.
    val front = rememberAppFront()
    LaunchedEffect(state, front) { front.whileInFront(ClockCheck) { state.followHour() } }

    // The account's foods, for the amount sheet an entry opens at its first press and for "Edit food".
    // The ingredients only when something needs them: a pressed entry asks for them itself, and so does the form of a food
    // being edited when the screen is made again with it open.
    LaunchedEffect(state, editFood) { if (editFood != null) state.needFoods() }
    editFood?.let { id -> state.foodOf(id) }?.let { food ->
        NewFoodScreen(api, FoodSource.TYPED, onSaved = { made, _ -> editFood = null; state.foodChanged(made) }, onCancel = { editFood = null }, edit = food, catalogue = state.foods.let { (it as? Load.Ready)?.value.orEmpty() })
        return
    }

    if (logging) {
        // Back asks for the day again: a food saved there without an answer in time may be logged all the same (issue 437).
        BackHandler(enabled = true) { logging = false; state.reload() }
        val start = logStart?.let { Json.decodeFromString(LogFoodState.Place.serializer(), it) }
        LogFoodScreen(api, state.date, onBack = { logging = false; state.foodsMayHaveChanged(); state.reload() }, onDone = { logged -> logging = false; state.scanned(logged.date, DiaryState.JustLogged(logged.label, logged.kcal, logged.entryIds)) }, scanner, start)
        return
    }

    Scaffold(
        // The line has a place of its own: the content ends above it, and snackbars show above it.
        bottomBar = { RefreshNotice(state.loaded) { state.reload() } },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                state.bar?.let { UndoBar(barText(it, t), onUndo = { state.undo() }) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    LogFoodButton(onClick = { logFrom(null) })
                    if (scanner != null) ScanButton(onClick = { scanning = true })
                }
            }
        },
        floatingActionButtonPosition = FabPosition.Center,
    ) { padding ->
        when (val current = state.day) {
            Load.Loading -> LoadingState(Modifier.padding(padding))
            is Load.Failed -> Column(Modifier.padding(padding)) {
                ErrorMessage(t(TrackingMsg.DIARY_LOAD_FAILED), current) { state.reload() }
            }
            is Load.Ready -> Column(Modifier.padding(padding).fillMaxSize().verticalScroll(scroll)) {
                Header(state) { state.show(it); scope.launch { scroll.scrollTo(0) } }
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    SummaryCard(current.value, state.numbers!!)
                    state.usual?.let { UsualBlock(it, isLogged = state::isLogged, onLog = state::logUsual) }
                    Timeline(current.value, onOpen = state::press, onMenu = { menuFor = it })
                    PicksBlock(state, onOpenRecipe, onPickMore = onOpenRecipes)
                }
            }
        }
    }

    if (scanning) {
        // It logs on the day shown, at the time it was opened.
        OpenScanner(
            api, { ScannerState.start(state.date, timeNow()) }, scanner,
            onClose = { if (it.picks.isEmpty()) scanning = false else logFrom(LogFoodState.Place(it.date, it.time, picks = it.picks)) },
            onNew = { it, barcode ->
                logFrom(LogFoodState.Place(it.date, it.time, picks = it.picks, newFood = FoodSource.BARCODE, scanned = ScanResult.Read(barcode)))
            },
            onLogged = { logged ->
                scanning = false
                state.scanned(logged.date, DiaryState.JustLogged(logged.label, logged.kcal, logged.entryIds))
            },
        )
    }

    EntrySheet(state, onMoveCopy = { movingEntry = it }, onEditFood = { editFood = it })
    state.inDialog?.let { entry ->
        EntryDialog(
            entry,
            editableFood = state.editableFood(entry),
            onEditFood = { id -> state.close(); editFood = id },
            onDismiss = state::close,
            onSave = { time, amount -> state.close(); state.edit(entry, time, amount) },
            onRemove = state::removeOpened,
        )
    }
    menuFor?.let { group ->
        MealMenu(group, state.date, state.now(), onCancel = { menuFor = null }) { action ->
            menuFor = null
            when (action) {
                MealAction.LOG_AGAIN -> state.logAgain(group)
                MealAction.COPY_TOMORROW -> state.copyToTomorrow(group)
                MealAction.COPY_DAY -> copyingMeal = group
                MealAction.SAVE_COMBO -> naming = group
                MealAction.REMOVE -> state.removeMeal(group)
            }
        }
    }
    movingEntry?.let { entry ->
        MoveOrCopy(
            moveTitle(entry, t), entry.date, entry.time.orEmpty(), onDismiss = { movingEntry = null },
            onCopy = { movingEntry = null; state.copyEntry(entry, it.date, it.time) },
            onMove = { movingEntry = null; state.moveEntry(entry, it.date, it.time) },
        )
    }
    copyingMeal?.let { group ->
        MoveOrCopy(
            t(TrackingMsg.MEAL_COPY_DAY), state.date, group.time, onDismiss = { copyingMeal = null },
            onCopy = { copyingMeal = null; state.copyMeal(group, it.date, it.time) }, onMove = null,
        )
    }
    naming?.let { group ->
        ComboNameDialog(onDismiss = { naming = null }, onSave = { name -> naming = null; state.saveAsCombo(group, name) })
    }
}

/** The text style of [size] sp and [weight], with figures of one width as the design has them. */
@Composable
internal fun diaryText(size: Int, weight: FontWeight = FontWeight.Normal): TextStyle =
    MaterialTheme.typography.bodyMedium.numeric().copy(fontSize = size.sp, fontWeight = weight, lineHeight = (size * 1.3f).sp)

/** The day's name with its date, and the strip of the week's days with a bar of the kcal eaten against the target. */
@Composable
private fun Header(state: DiaryState, onShow: (String) -> Unit) {
    val t = LocalStrings.current
    val date = state.date
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            Text(
                if (date == state.today) t(AppMsg.TAB_TODAY) else dayLabel(date, t.locale),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (date == state.today) Text(dayLabel(date, t.locale), style = diaryText(14), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth()) {
            state.week.forEachIndexed { index, dayDate ->
                DayCell(
                    name = t.locale.dayNames[index],
                    dayDate = dayDate,
                    shown = dayDate == date,
                    isToday = dayDate == state.today,
                    fill = state.dayFill(dayDate),
                    onClick = { onShow(dayDate) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** One day of the strip: its name, its number (filled when it is the one shown) and its bar. */
@Composable
private fun DayCell(name: String, dayDate: String, shown: Boolean, isToday: Boolean, fill: Float, onClick: () -> Unit, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val app = MaterialTheme.appColors
    val t = LocalStrings.current
    Column(
        modifier.clickable(role = Role.Button, onClickLabel = dayLabel(dayDate, t.locale), onClick = onClick).heightIn(min = 44.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(name, style = diaryText(11, FontWeight.SemiBold), color = colors.onSurfaceVariant, maxLines = 1)
        Box(Modifier.size(34.dp).background(if (shown) colors.primary else Color.Transparent, CircleShape), contentAlignment = Alignment.Center) {
            Text(
                dayDate.substringAfterLast('-').toInt().toString(),
                style = diaryText(15, FontWeight.Bold),
                color = if (shown) colors.onPrimary else if (isToday) colors.primary else colors.onSurface,
            )
        }
        Box(Modifier.width(22.dp).height(3.dp).background(app.line, RoundedCornerShape(2.dp)).clip(RoundedCornerShape(2.dp))) {
            Box(Modifier.fillMaxWidth(fill).height(3.dp).background(app.greenText))
        }
    }
}

/** The ring with the kcal left, the four bars, and what the day has eaten of its target in words. */
@Composable
private fun SummaryCard(day: DiaryDay, numbers: DayNumbers) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    // At a large font on a narrow phone the bars would lose their names: the card gives up some of its margins then.
    val large = LocalDensity.current.fontScale > 1.15f
    AppCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(if (large) 16.dp else 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(if (large) 12.dp else 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Ring(numbers)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (bar in numbers.bars) Bar(bar, t)
                }
            }
            Text(
                numbers.target?.let { t(TrackingMsg.EATEN_OF, numbers.eaten, it) } ?: t(TrackingMsg.EATEN_ONLY, numbers.eaten),
                style = diaryText(13),
                color = colors.onSurfaceVariant,
            )
            // Without a profile there are no targets to count against.
            if (day.targets == null) Text(t(TrackingMsg.SET_UP_PROFILE_HINT), style = diaryText(13), color = colors.onSurfaceVariant)
        }
    }
}

/** The ring of 124 dp: the day's kcal as a part of its target, and in its middle the kcal left, or over when over. */
@Composable
private fun Ring(numbers: DayNumbers) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val track = MaterialTheme.appColors.track
    val filled = if (numbers.over) colors.error else colors.primary
    Box(Modifier.size(124.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val stroke = 12.dp.toPx()
            val inset = stroke / 2 + 4.dp.toPx()
            val arc = Size(size.width - 2 * inset, size.height - 2 * inset)
            drawArc(track, 0f, 360f, useCenter = false, topLeft = Offset(inset, inset), size = arc, style = Stroke(stroke))
            if (numbers.ring > 0f) {
                drawArc(filled, -90f, 360f * numbers.ring, useCenter = false, topLeft = Offset(inset, inset), size = arc, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val left = numbers.left
            Text(
                (if (left == null) numbers.eaten else kotlin.math.abs(left)).toString(),
                style = diaryText(30, FontWeight.ExtraBold).copy(letterSpacing = (-0.03).em, lineHeight = 30.sp),
                color = if (numbers.over) colors.error else colors.onSurface,
                maxLines = 1,
            )
            Text(
                t(if (left == null) TrackingMsg.KCAL_EATEN_LABEL else if (numbers.over) TrackingMsg.KCAL_OVER else TrackingMsg.KCAL_LEFT),
                style = diaryText(11, FontWeight.SemiBold),
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
                maxLines = 1,
            )
        }
    }
}

/** One nutrient: its name, grams eaten of its target, and a bar in its own colour. */
@Composable
private fun Bar(bar: NutrientBar, t: Strings) {
    val app = MaterialTheme.appColors
    val name = when (bar.nutrient) {
        Nutrient.PROTEIN -> TrackingMsg.NUTRIENT_PROTEIN
        Nutrient.FIBRE -> TrackingMsg.NUTRIENT_FIBRE
        Nutrient.CARBS -> TrackingMsg.NUTRIENT_CARBS
        Nutrient.FAT -> TrackingMsg.NUTRIENT_FAT
    }
    val color = when (bar.nutrient) {
        Nutrient.PROTEIN -> app.protein
        Nutrient.FIBRE -> app.fibre
        Nutrient.CARBS -> app.carbs
        Nutrient.FAT -> app.fat
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            Text(t(name), style = diaryText(13, FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Text(
                bar.target?.let { t(TrackingMsg.NUTRIENT_OF, bar.eaten, it) } ?: t(TrackingMsg.NUTRIENT_ONLY, bar.eaten),
                style = diaryText(12),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(app.track)) {
            Box(Modifier.fillMaxWidth(bar.fraction).height(5.dp).background(color, RoundedCornerShape(3.dp)))
        }
    }
}

/**
 * The entries without a time in a card above the timeline, then the groups on the timeline by their time; or a line
 * saying the day is empty.
 */
@Composable
private fun Timeline(day: DiaryDay, onOpen: (DiaryEntry) -> Unit, onMenu: (DiaryGroup) -> Unit) {
    val t = LocalStrings.current
    val line = MaterialTheme.appColors.line
    if (day.untimed.isEmpty() && day.groups.isEmpty()) {
        Text(t(TrackingMsg.EMPTY_DAY), style = diaryText(13), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    // The entries from before times are no meal: they have no menu.
    if (day.untimed.isNotEmpty()) GroupCard(t(TrackingMsg.NO_TIME_GROUP), false, day.untimed, onOpen, null, Modifier.fillMaxWidth())
    if (day.groups.isEmpty()) return
    Column(
        Modifier.drawBehind {
            // The line the times hang on: in the middle of their column, from the first time to the last.
            drawLine(line, Offset(21.dp.toPx(), 20.dp.toPx()), Offset(21.dp.toPx(), size.height - 20.dp.toPx()), strokeWidth = 1.dp.toPx())
        },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (group in day.groups) GroupRow(group, onOpen, onMenu = { onMenu(group) })
    }
}

/** A group on the timeline: its time in a column of its own (on the ground, so that the line passes behind it) and its card. */
@Composable
private fun GroupRow(group: DiaryGroup, onOpen: (DiaryEntry) -> Unit, onMenu: () -> Unit) {
    val t = LocalStrings.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
        Text(
            group.time,
            style = diaryText(12, FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.padding(top = 14.dp).width(44.dp).background(MaterialTheme.colorScheme.background).padding(vertical = 3.dp),
        )
        // A combo or a recipe logged names its group; any other reads as how many foods it holds.
        GroupCard(mealName(group, t), group.name != null, group.entries, onOpen, { MealMenuButton(group, onMenu) }, Modifier.weight(1f))
    }
}

/** A card of entries under [label] with what they add up to and the [menu] of a meal, each entry a row to tap. */
@Composable
private fun GroupCard(label: String, named: Boolean, entries: List<DiaryEntry>, onOpen: (DiaryEntry) -> Unit, menu: (@Composable () -> Unit)?, modifier: Modifier) {
    val t = LocalStrings.current
    val shape = RoundedCornerShape(20.dp)
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier.hairlineShadow(shape).background(MaterialTheme.colorScheme.surfaceContainer, shape).padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 6.dp),
    ) {
        // The label stays whole; what the group adds up to takes the rest of the line, and wraps when the screen is narrow.
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = diaryText(13, FontWeight.Bold), color = if (named) MaterialTheme.appColors.greenText else muted, maxLines = 1, softWrap = false, modifier = Modifier.padding(end = 8.dp))
            Text(t(TrackingMsg.GROUP_NUMBERS, entries.kcalSum(), entries.proteinSum()), style = diaryText(13), color = muted, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
            // The dots reach into the card's margin, as the design has them, so the numbers keep their room.
            menu?.let { Box(Modifier.padding(start = 4.dp).offset(x = 10.dp)) { it() } }
        }
        for (entry in entries) EntryRow(entry, onClick = { onOpen(entry) })
    }
}

/** An entry: its name and amount, and its kcal when known. */
@Composable
private fun EntryRow(entry: DiaryEntry, onClick: () -> Unit) {
    val t = LocalStrings.current
    val food = entry.food
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(food?.name ?: entry.description, style = diaryText(15, FontWeight.Medium), maxLines = 2, overflow = TextOverflow.Ellipsis)
            food?.let { Text(foodAmount(it.amount, it.unit, t), style = diaryText(12), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        entry.shownKcal()?.let { Text(t(TrackingMsg.ENTRY_KCAL, it), style = diaryText(14, FontWeight.SemiBold), maxLines = 1) }
    }
}

/**
 * The scanner's button beside "Log food" (issue 523): round, forest with a lime barcode, the one button of the diary with an
 * icon only (`docs/design/log-ux/README.md`), so it has a spoken name.
 */
@Composable
private fun ScanButton(onClick: () -> Unit) {
    val t = LocalStrings.current
    val app = MaterialTheme.appColors
    Box(
        Modifier.shadow(10.dp, CircleShape).clip(CircleShape).background(app.forest)
            .clickable(role = Role.Button, onClick = onClick).size(52.dp)
            .semantics { contentDescription = t(TrackingMsg.SCAN_OPEN) },
        contentAlignment = Alignment.Center,
    ) { Icon(AppIcons.Barcode, contentDescription = null, tint = app.lime, modifier = Modifier.size(22.dp)) }
}

/** "Log food": a pill in green that floats above the bottom bar, so that it is in reach wherever the day is scrolled to. */
@Composable
private fun LogFoodButton(onClick: () -> Unit) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(26.dp)
    // The plus is lime on the light green, and as the text on the dark one, where lime does not stand out.
    val plus = if (colors.primary.luminance() > 0.5f) colors.onPrimary else MaterialTheme.appColors.lime
    Row(
        Modifier.shadow(10.dp, shape).clip(shape).background(colors.primary).clickable(role = Role.Button, onClick = onClick)
            .height(52.dp).padding(start = 18.dp, end = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(AppIcons.Add, contentDescription = null, tint = plus, modifier = Modifier.size(20.dp))
        Text(t(TrackingMsg.LOG_FOOD), style = MaterialTheme.typography.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.Bold), color = colors.onPrimary, maxLines = 1)
    }
}

/**
 * The fields of the sheet that opens on [entry]: its name, its time and (for a food that is still there) its amount, and for a food
 * of the account's own ([editableFood]) "Edit food", which opens its form; the entry keeps the numbers it was counted with. Apart
 * from the dialog so that a picture can show it: a dialog with a focused field never lets the screenshot test's clock rest.
 */
@Composable
internal fun EntryFields(
    entry: DiaryEntry,
    timeText: String,
    onTime: (String) -> Unit,
    amountText: String,
    onAmount: (String) -> Unit,
    editableFood: Ingredient?,
    onEditFood: (Long) -> Unit,
) {
    val t = LocalStrings.current
    val food = entry.food?.takeIf { it.ingredientId != null }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(entry.food?.name ?: entry.description, style = MaterialTheme.typography.bodyMedium)
        AppTextField(timeText, onTime, label = { Text(t(TrackingMsg.ENTRY_TIME)) }, singleLine = true, keyboardOptions = Typing.Plain, modifier = Modifier.fillMaxWidth())
        if (food != null) {
            AppTextField(
                amountText, onAmount,
                label = { Text(t(TrackingMsg.ENTRY_AMOUNT, food.unit)) },
                singleLine = true,
                keyboardOptions = Typing.Plain.copy(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        editableFood?.let { TextButton(onClick = { onEditFood(it.id) }) { Text(t(TrackingMsg.ENTRY_EDIT_FOOD)) } }
    }
}

/**
 * What a tap on [entry] opens: its time, and for a food still in the catalogue its amount in the unit it was logged in,
 * to save, and to remove it; for a food of the account's own ([editableFood]) also "Edit food", which opens its form. A typed entry, or a food that is gone, can change its time and be removed.
 */
@Composable
private fun EntryDialog(entry: DiaryEntry, editableFood: Ingredient?, onEditFood: (Long) -> Unit, onDismiss: () -> Unit, onSave: (time: String?, amount: Double?) -> Unit, onRemove: () -> Unit) {
    val t = LocalStrings.current
    val food = entry.food?.takeIf { it.ingredientId != null }
    var timeText by remember { mutableStateOf(entry.time.orEmpty()) }
    var amountText by remember { mutableStateOf(food?.let { formatAmount(it.amount, t.locale) }.orEmpty()) }
    // A blank time is fine for an entry that has none: it stays without.
    val time = if (timeText.isBlank() && entry.time == null) null else entryTime(timeText)
    val timeValid = time != null || (timeText.isBlank() && entry.time == null)
    val amount = amountText.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 }
    val amountValid = food == null || amount != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t(TrackingMsg.ENTRY_TITLE)) },
        text = { EntryFields(entry, timeText, { timeText = it }, amountText, { amountText = it }, editableFood, onEditFood) },
        confirmButton = {
            Row {
                TextButton(onClick = onRemove) { Text(t(CommonMsg.REMOVE), color = MaterialTheme.colorScheme.error) }
                TextButton(enabled = timeValid && amountValid, onClick = { onSave(time, amount.takeIf { food != null }) }) { Text(t(CommonMsg.SAVE)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t(CommonMsg.CANCEL)) } },
    )
}
