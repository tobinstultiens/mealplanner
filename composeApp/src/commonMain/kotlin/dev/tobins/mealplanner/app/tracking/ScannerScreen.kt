package dev.tobins.mealplanner.app.tracking

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import dev.tobins.mealplanner.app.BackHandler
import dev.tobins.mealplanner.app.ApiClient
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ingredients.BarcodeScanner
import dev.tobins.mealplanner.app.ingredients.barcodeIn
import dev.tobins.mealplanner.app.ingredients.groupedBarcode
import dev.tobins.mealplanner.app.recipes.unitLabel
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.AppSnackbarHost
import dev.tobins.mealplanner.app.ui.AppTextField
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.MealPlannerTheme
import dev.tobins.mealplanner.app.ui.Overlay
import dev.tobins.mealplanner.app.ui.PrimaryButton
import dev.tobins.mealplanner.app.ui.SecondaryButton
import dev.tobins.mealplanner.app.ui.aimingFrame
import dev.tobins.mealplanner.app.ui.appColors
import dev.tobins.mealplanner.app.ui.dayLabel
import dev.tobins.mealplanner.app.ui.formatAmount
import dev.tobins.mealplanner.app.ui.quietOutline
import kotlin.math.roundToInt

/**
 * The diary's scanner (issue 523), as `docs/design/log-ux/Scan.dc.html` draws it, over the whole app ([Overlay]): close, the
 * day and time it logs at and the torch at the top; the camera's picture in the aiming frame ([BarcodeScanner.Picture]) with
 * a line under it; "Type the number instead". A product of the account's opens its sheet over the camera ([FoundSheet]); the
 * foods waiting after "Add, scan next" show at the bottom with "Log at" ([WaitingBar]). The camera's part is always dark, as
 * the design draws it; the sheet and the bar are in the app's theme.
 *
 * What the scanner loads and sends is [state]'s. [onNew] gets a barcode the account has no food of, [onLogged] what was
 * logged, [onClose] that it was closed (with the foods waiting, if any, which the caller takes on), [onHandBack] the foods
 * for Log food to log when it was opened there. Back closes what is open over the camera first. [scanner] is the camera, or
 * null where there is none: then only the number can be typed.
 */
@Composable
internal fun ScannerScreen(
    state: ScannerState,
    scanner: BarcodeScanner?,
    snackbar: SnackbarHostState,
    onClose: () -> Unit,
    onNew: (String) -> Unit,
    onLogged: (ScannerState.Logged) -> Unit,
    onHandBack: (List<Pick.OfFood>) -> Unit = {},
) {
    // The permission is asked here, on the first press (the design's caption): the camera is live once it is answered.
    // A scanner made again by a turn of the phone keeps a refusal and does not ask it again.
    LaunchedEffect(state, scanner) {
        if (scanner == null) state.cameraUnavailable()
        else if (state.camera != ScannerState.Camera.REFUSED) scanner.askCamera(state::cameraAnswered)
    }
    // Allowed in the phone's settings meanwhile (the scanner reads it again when the app is resumed): the camera is live.
    val allowedNow = scanner?.cameraAllowed == true
    LaunchedEffect(state, allowedNow) {
        if (allowedNow && state.camera == ScannerState.Camera.REFUSED) state.cameraAnswered(true)
    }
    // Opened from a screen with its keyboard up (Log food's search), the keyboard would cover the sheet and the foods
    // waiting: it goes, with the focus, when the scanner opens and when the field of "Type the number instead" is left.
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(state, state.typing) {
        if (!state.typing) {
            focus.clearFocus(force = true)
            keyboard?.hide()
        }
    }
    Overlay {
        BackHandler(enabled = true) {
            when {
                state.sheet != null -> state.closeSheet()
                else -> onClose()
            }
        }
        MealPlannerTheme(dark = true) {
            Surface(Modifier.matchParentSize(), color = MaterialTheme.colorScheme.background) {
                Camera(state, scanner, onClose, onNew)
            }
        }
        val sheet = state.sheet
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            AppSnackbarHost(snackbar)
            if (sheet != null) {
                FoundSheet(state, sheet, onAdd = state::addAndScanNext, onLog = { state.logSheet(onLogged, onHandBack) })
            } else if (state.waitingCount > 0) {
                WaitingBar(state, onLog = { state.logWaiting(onLogged, onHandBack) })
            }
        }
        if (state.typing) TypeNumberDialog(onDismiss = state::cancelTyping, onLookUp = { state.typed(it, onNew) })
    }
}

/**
 * The scanner over the diary or Log food, its state its own, starting at [start] (kept for a re-created activity, as what it
 * read and the foods waiting). [onClose] and [onNew] get the state, whose [ScannerState.picks] are the foods waiting as Log
 * food picks them.
 */
@Composable
internal fun OpenScanner(
    api: ApiClient,
    start: () -> ScannerState.Place,
    scanner: BarcodeScanner?,
    onClose: (ScannerState) -> Unit,
    onNew: (ScannerState, String) -> Unit,
    onLogged: (ScannerState.Logged) -> Unit = {},
    onHandBack: (List<Pick.OfFood>) -> Unit = {},
) {
    val latest = rememberUpdatedState(LocalStrings.current)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val server = remember(api) { api.scannerServer() }
    fun newState(place: ScannerState.Place) = ScannerState(server, scope, { latest.value }, { snackbar.showSnackbar(it) }, place)
    val state = rememberSaveable(server, saver = ScannerState.saver(::newState)) { newState(start()) }
    ScannerScreen(
        state, scanner, snackbar,
        onClose = { onClose(state) },
        onNew = { barcode -> onNew(state, barcode) },
        onLogged = onLogged,
        onHandBack = onHandBack,
    )
}

/** The text style of [size] sp and [weight], with figures of one width as the design has them. */
@Composable
private fun text(size: Int, weight: FontWeight = FontWeight.Normal) = diaryText(size, weight)

/** The camera's part: the controls at the top, the frame with the picture, the line under it and "Type the number instead". */
@Composable
private fun Camera(state: ScannerState, scanner: BarcodeScanner?, onClose: () -> Unit, onNew: (String) -> Unit) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundControl(t(TrackingMsg.SCAN_CLOSE), AppIcons.Close, lit = false, onClick = onClose)
            Text(
                t(TrackingMsg.SCAN_LOGS_ON, dayLabel(state.date, t.locale), state.time),
                Modifier.weight(1f),
                style = text(14, FontWeight.Bold),
                textAlign = TextAlign.Center,
            )
            if (state.hasTorch) {
                RoundControl(
                    t(TrackingMsg.SCAN_TORCH), if (state.torch) AppIcons.Torch else AppIcons.TorchOff, lit = state.torch,
                    onClick = state::toggleTorch,
                    state = t(if (state.torch) TrackingMsg.SCAN_TORCH_ON else TrackingMsg.SCAN_TORCH_OFF),
                )
            } else {
                // The day stays in the middle without a torch.
                Spacer(Modifier.size(44.dp))
            }
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 40.dp, start = 24.dp, end = 24.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            val frame = RoundedCornerShape(22.dp)
            Box(
                Modifier.widthIn(max = 290.dp).fillMaxWidth().aspectRatio(290f / 190f).clip(frame).background(colors.surfaceContainer).aimingFrame(frame),
                contentAlignment = Alignment.Center,
            ) {
                if (state.camera == ScannerState.Camera.ON && scanner != null) {
                    scanner.Picture(
                        Modifier.matchParentSize().clearAndSetSemantics {},
                        reading = state.reading,
                        torch = state.torch,
                        onRead = { state.read(it, onNew) },
                        onTorch = state::torchKnown,
                        onUnavailable = state::cameraUnavailable,
                    )
                }
            }
            Text(
                helpLine(state, t),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = text(14),
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            if (state.camera == ScannerState.Camera.REFUSED && scanner != null) {
                TextButton(onClick = scanner::openSettings) { Text(t(TrackingMsg.SCAN_SETTINGS), style = text(14, FontWeight.SemiBold), color = MaterialTheme.appColors.greenText) }
            }
            val shape = RoundedCornerShape(14.dp)
            Box(
                Modifier.heightIn(min = 44.dp).clip(shape).quietOutline(shape).clickable(role = Role.Button, onClick = state::typeNumber).padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) { Text(t(TrackingMsg.SCAN_TYPE), style = text(14, FontWeight.SemiBold), textAlign = TextAlign.Center) }
        }
    }
}

/** The line under the frame: what to do, what was read and is being looked up, or why the camera is not there. */
private fun helpLine(state: ScannerState, t: Strings): String {
    val read = state.lastRead?.let(::groupedBarcode)
    return when {
        read != null && state.looking -> t(TrackingMsg.SCAN_LOOKING, read)
        read != null -> t(TrackingMsg.SCAN_READ, read)
        state.camera == ScannerState.Camera.REFUSED -> t(TrackingMsg.SCAN_REFUSED)
        state.camera == ScannerState.Camera.UNAVAILABLE -> t(TrackingMsg.SCAN_UNAVAILABLE)
        else -> t(TrackingMsg.SCAN_HOLD)
    }
}

/** A square button of 44 dp with rounded corners on the quiet fill, as the scanner's close and torch; [lit] on lime. */
@Composable
private fun RoundControl(description: String, icon: ImageVector, lit: Boolean, onClick: () -> Unit, state: String? = null) {
    val app = MaterialTheme.appColors
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(if (lit) app.lime else app.quietFill)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = description
                if (state != null) stateDescription = state
            },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, contentDescription = null, Modifier.size(20.dp), tint = if (lit) MaterialTheme.colorScheme.background else MaterialTheme.colorScheme.onSurface) }
}

/**
 * The sheet of a product the account has, over the camera: where it was found, its name, how often it was logged and the
 * amount of last time; less and more with the kcal and what it weighs; its units; "Add, scan next" and "Log at".
 */
@Composable
private fun FoundSheet(state: ScannerState, sheet: AmountSheetState, onAdd: () -> Unit, onLog: () -> Unit) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    Column(
        Modifier.fillMaxWidth().shadow(16.dp, shape).clip(shape).background(colors.surfaceContainer)
            .semantics { paneTitle = t(TrackingMsg.AMOUNT_OF, sheet.food.name) }
            .navigationBarsPadding()
            // At a large font on a small phone the sheet is taller than the screen: it scrolls, as the amount sheet does.
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                t(TrackingMsg.SCAN_FOUND).uppercase(),
                style = text(12, FontWeight.Bold).copy(letterSpacing = 0.04.em),
                color = MaterialTheme.appColors.greenText,
            )
            Text(sheet.food.name, style = text(19, FontWeight.Bold).copy(letterSpacing = (-0.015).em), maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(loggedLine(state, sheet, t), style = text(13), color = colors.onSurfaceVariant)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Stepper(sheet)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                sheet.kcal?.let { Text(t(TrackingMsg.ENTRY_KCAL, it), style = text(17, FontWeight.Bold), maxLines = 1) }
                amountLine(sheet, t)?.let { Text(it, style = text(12), color = colors.onSurfaceVariant) }
            }
        }
        Units(sheet)
        val ready = sheet.ready && !state.busy
        // Half the width each, as the amount sheet's: "Log at 16:00" keeps its line on the narrowest phone.
        val padding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(onAdd, Modifier.weight(1f).fillMaxHeight().heightIn(min = 52.dp), enabled = ready, contentPadding = padding) {
                Text(t(TrackingMsg.SCAN_ADD_NEXT), style = text(15, FontWeight.SemiBold), textAlign = TextAlign.Center)
            }
            PrimaryButton(onLog, Modifier.weight(1f).fillMaxHeight().heightIn(min = 52.dp), enabled = ready, contentPadding = padding) {
                Text(t(TrackingMsg.LOG_AT, state.time), style = text(15, FontWeight.Bold), textAlign = TextAlign.Center)
            }
        }
    }
}

/** `Logged 6 times, last as 1 bar`; once, or not yet. */
private fun loggedLine(state: ScannerState, sheet: AmountSheetState, t: Strings): String {
    val last = foodAmount(sheet.startAmount, sheet.startUnit, t)
    return when {
        !sheet.lastTime || state.timesLogged == 0 -> t(TrackingMsg.SCAN_NOT_LOGGED)
        state.timesLogged == 1 -> t(TrackingMsg.SCAN_LOGGED_ONCE, last)
        else -> t(TrackingMsg.SCAN_LOGGED_TIMES, state.timesLogged, last)
    }
}

/** `55 g · 20 g protein`: what the amount weighs, and its protein when it is known. */
private fun amountLine(sheet: AmountSheetState, t: Strings): String? {
    val weight = sheet.weight?.let { "${formatAmount(it.roundToInt().toDouble(), t.locale)} ${unitLabel(sheet.baseUnit, t)}" } ?: return null
    val protein = sheet.counted.proteinG ?: return weight
    return t(TrackingMsg.SCAN_AMOUNT, weight, formatAmount(protein.roundToInt().toDouble(), t.locale))
}

/** Less, the amount and more, on the track's ground. */
@Composable
private fun Stepper(sheet: AmountSheetState) {
    val t = LocalStrings.current
    Row(
        Modifier.height(52.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.appColors.track),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepKey("−", t(TrackingMsg.SCAN_LESS), sheet::less)
        Text(
            sheet.text,
            Modifier.widthIn(min = 48.dp).semantics { contentDescription = foodAmount(sheet.amount ?: 0.0, sheet.unit, t) },
            style = text(22, FontWeight.ExtraBold),
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        StepKey("+", t(TrackingMsg.SCAN_MORE), sheet::more)
    }
}

@Composable
private fun StepKey(symbol: String, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(width = 48.dp, height = 52.dp).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { Text(symbol, style = text(22)) }
}

/** The foods waiting after "Add, scan next": how many and their kcal, and "Log at". */
@Composable
private fun WaitingBar(state: ScannerState, onLog: () -> Unit) {
    val t = LocalStrings.current
    val shape = RoundedCornerShape(18.dp)
    Row(
        Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 24.dp).fillMaxWidth()
            .clip(shape).background(MaterialTheme.colorScheme.surfaceContainer).padding(start = 16.dp, top = 10.dp, end = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val count = state.waitingCount
            Text(
                if (count == 1) t(TrackingMsg.SCAN_WAITING_ONE, state.waitingKcal) else t(TrackingMsg.SCAN_WAITING_MANY, count, state.waitingKcal),
                style = text(15, FontWeight.Bold),
            )
            Text(t(TrackingMsg.SCAN_WAITING_HINT), style = text(12), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        PrimaryButton(onLog, Modifier.heightIn(min = 48.dp), enabled = !state.busy) {
            Text(t(TrackingMsg.LOG_AT, state.time), style = text(15, FontWeight.Bold), maxLines = 1)
        }
    }
}

/** The number under the barcode, typed: looked up as the camera's reading is once it is 8 to 14 digits. */
@Composable
private fun TypeNumberDialog(onDismiss: () -> Unit, onLookUp: (String) -> Unit) {
    val t = LocalStrings.current
    var number by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t(TrackingMsg.SCAN_TYPE_TITLE)) },
        text = {
            AppTextField(
                number, { number = it },
                placeholder = { Text(t(TrackingMsg.SCAN_TYPE_FIELD)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                description = t(TrackingMsg.SCAN_TYPE_TITLE),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = { TextButton(enabled = barcodeIn(number) != null, onClick = { onLookUp(number) }) { Text(t(TrackingMsg.SCAN_LOOK_UP)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t(CommonMsg.CANCEL)) } },
    )
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}
