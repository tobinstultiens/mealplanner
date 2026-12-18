package dev.tobins.mealplanner.app.ingredients

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.tobins.mealplanner.app.BackHandler
import dev.tobins.mealplanner.app.LocalStrings
import dev.tobins.mealplanner.app.Strings
import dev.tobins.mealplanner.app.ui.AppIcons
import dev.tobins.mealplanner.app.ui.AppSnackbarHost
import dev.tobins.mealplanner.app.ui.AppTextField
import dev.tobins.mealplanner.app.ui.CommonMsg
import dev.tobins.mealplanner.app.ui.MealPlannerTheme
import dev.tobins.mealplanner.app.ui.Overlay
import dev.tobins.mealplanner.app.ui.Typing
import dev.tobins.mealplanner.app.ui.aimingFrame
import dev.tobins.mealplanner.app.ui.appColors
import dev.tobins.mealplanner.app.ui.numeric
import dev.tobins.mealplanner.app.ui.quietOutline

/*
 * The camera of the scanner that `docs/design/log-ux/Scan.dc.html` draws (issue 523), apart from what a scan ends in: the
 * diary's scanner logs the food it finds (`tracking/ScannerScreen.kt`), the recipe editor's adds it to the recipe (issue
 * 640). Both draw this part, so that the camera looks and works the same wherever a pack is scanned.
 */

/** Whether the camera may be used, as far as it is known; [ASKING] until the permission is answered. */
enum class CameraAccess { ASKING, ON, REFUSED, UNAVAILABLE }

/**
 * What the camera's part of a scanner shows and is told: whether the camera may be used ([camera]), the torch, the field
 * of "Type the number instead" ([typing]) and the barcode read last while it is looked up ([lastRead], [looking]). What a
 * barcode is looked up for, and what the camera reads while ([reading]), is the scanner's that extends it. [refused] and
 * [typing] start as a re-created activity kept them, as does [read].
 */
abstract class BarcodeCameraState(refused: Boolean, typing: Boolean, read: String?) {
    var camera: CameraAccess by mutableStateOf(if (refused) CameraAccess.REFUSED else CameraAccess.ASKING)
        private set

    /** Whether the torch is lit. */
    var torch: Boolean by mutableStateOf(false)
        private set

    /** Whether the camera has a torch, as it says once it is open. */
    var hasTorch: Boolean by mutableStateOf(false)
        private set

    /** Whether the number is being typed instead ("Type the number instead"). */
    var typing: Boolean by mutableStateOf(typing)
        protected set

    /** The barcode read last, while its lookup runs or what it found is open; null while the camera waits for one. */
    var lastRead: String? by mutableStateOf(read)
        protected set

    /** Whether a barcode is being looked up. */
    var looking: Boolean by mutableStateOf(false)
        protected set

    /** Whether the camera reads barcodes now. */
    abstract val reading: Boolean

    /** The camera's permission was answered: [allowed] or not. */
    fun cameraAnswered(allowed: Boolean) {
        camera = if (allowed) CameraAccess.ON else CameraAccess.REFUSED
    }

    /** The camera could not be opened. */
    fun cameraUnavailable() {
        camera = CameraAccess.UNAVAILABLE
    }

    /** The camera said whether it has a torch. */
    fun torchKnown(has: Boolean) {
        hasTorch = has
        if (!has) torch = false
    }

    fun toggleTorch() {
        if (hasTorch) torch = !torch
    }

    /** Opens the field to type the number in, in place of the camera's reading. */
    open fun typeNumber() {
        typing = true
    }

    fun cancelTyping() {
        typing = false
    }
}

/**
 * The scanner's camera over the whole app ([Overlay]), always dark as the design draws it: close, [title] and the torch at
 * the top; the camera's picture in the aiming frame ([BarcodeScanner.Picture]) with a line under it; "Type the number
 * instead". [bottom] is drawn over it at the bottom, in the app's theme, under the [snackbar]. Each barcode the camera reads
 * goes to [onRead] and the number typed to [onTyped]; [onClose] is the close button, [onBack] the system's Back. [scanner]
 * is the camera, or null where there is none: then only the number can be typed.
 */
@Composable
internal fun ScanCameraScreen(
    state: BarcodeCameraState,
    scanner: BarcodeScanner?,
    title: String,
    snackbar: SnackbarHostState,
    onClose: () -> Unit,
    onBack: () -> Unit,
    onRead: (String) -> Unit,
    onTyped: (String) -> Unit,
    bottom: @Composable ColumnScope.() -> Unit = {},
) {
    // The permission is asked here, on the first press (the design's caption): the camera is live once it is answered.
    // A scanner made again by a turn of the phone keeps a refusal and does not ask it again. Android's question takes the
    // app's window from the screen at once: it is asked after the first frame, so that the person sees this screen (and its
    // taps are this screen's) before it is up, and not the one behind until the first frame after the answer.
    LaunchedEffect(state, scanner) {
        if (scanner == null) {
            state.cameraUnavailable()
        } else if (state.camera != CameraAccess.REFUSED) {
            withFrameNanos { }
            scanner.askCamera(state::cameraAnswered)
        }
    }
    // Allowed in the phone's settings meanwhile (the scanner reads it again when the app is resumed): the camera is live.
    val allowedNow = scanner?.cameraAllowed == true
    LaunchedEffect(state, allowedNow) {
        if (allowedNow && state.camera == CameraAccess.REFUSED) state.cameraAnswered(true)
    }
    // Opened from a screen with its keyboard up (a search), the keyboard would cover what opens over the camera: it goes,
    // with the focus, when the scanner opens and when the field of "Type the number instead" is left.
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(state, state.typing) {
        if (!state.typing) {
            focus.clearFocus(force = true)
            keyboard?.hide()
        }
    }
    Overlay {
        BackHandler(enabled = true, onBack = onBack)
        MealPlannerTheme(dark = true) {
            Surface(Modifier.matchParentSize(), color = MaterialTheme.colorScheme.background) {
                Camera(state, scanner, title, onClose, onRead)
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
            AppSnackbarHost(snackbar)
            bottom()
        }
        if (state.typing) TypeNumberDialog(onDismiss = state::cancelTyping, onLookUp = onTyped)
    }
}

/** The text style of [size] sp and [weight], with figures of one width as the design has them. */
@Composable
private fun text(size: Int, weight: FontWeight = FontWeight.Normal): TextStyle =
    MaterialTheme.typography.bodyMedium.numeric().copy(fontSize = size.sp, fontWeight = weight, lineHeight = (size * 1.3f).sp)

/** The camera's part: the controls at the top, the frame with the picture, the line under it and "Type the number instead". */
@Composable
private fun Camera(state: BarcodeCameraState, scanner: BarcodeScanner?, title: String, onClose: () -> Unit, onRead: (String) -> Unit) {
    val t = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    // The picture (the preview's view, the camera's provider) takes long to make: it is made in the frame after the camera was
    // allowed, so that this one, with "Type the number instead", is drawn and takes taps without waiting for it.
    val live = state.camera == CameraAccess.ON
    var pictureDue by remember { mutableStateOf(false) }
    LaunchedEffect(live) {
        if (live) withFrameNanos { }
        pictureDue = live
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundControl(t(IngredientsMsg.SCAN_CLOSE), AppIcons.Close, lit = false, onClick = onClose)
            Text(title, Modifier.weight(1f), style = text(14, FontWeight.Bold), textAlign = TextAlign.Center)
            if (state.hasTorch) {
                RoundControl(
                    t(IngredientsMsg.SCAN_TORCH), if (state.torch) AppIcons.Torch else AppIcons.TorchOff, lit = state.torch,
                    onClick = state::toggleTorch,
                    state = t(if (state.torch) IngredientsMsg.SCAN_TORCH_ON else IngredientsMsg.SCAN_TORCH_OFF),
                )
            } else {
                // The title stays in the middle without a torch.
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
                if (pictureDue && scanner != null) {
                    scanner.Picture(
                        Modifier.matchParentSize().clearAndSetSemantics {},
                        reading = state.reading,
                        torch = state.torch,
                        onRead = onRead,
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
            if (state.camera == CameraAccess.REFUSED && scanner != null) {
                TextButton(onClick = scanner::openSettings) { Text(t(IngredientsMsg.SCAN_SETTINGS), style = text(14, FontWeight.SemiBold), color = MaterialTheme.appColors.greenText) }
            }
            val shape = RoundedCornerShape(14.dp)
            Box(
                Modifier.heightIn(min = 44.dp).clip(shape).quietOutline(shape).clickable(role = Role.Button, onClick = state::typeNumber).padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) { Text(t(IngredientsMsg.CAMERA_TYPE), style = text(14, FontWeight.SemiBold), textAlign = TextAlign.Center) }
        }
    }
}

/** The line under the frame: what to do, what was read and is being looked up, or why the camera is not there. */
private fun helpLine(state: BarcodeCameraState, t: Strings): String {
    val read = state.lastRead?.let(::groupedBarcode)
    return when {
        read != null && state.looking -> t(IngredientsMsg.CAMERA_LOOKING, read)
        read != null -> t(IngredientsMsg.CAMERA_READ, read)
        state.camera == CameraAccess.REFUSED -> t(IngredientsMsg.CAMERA_REFUSED)
        state.camera == CameraAccess.UNAVAILABLE -> t(IngredientsMsg.CAMERA_UNAVAILABLE)
        else -> t(IngredientsMsg.CAMERA_HOLD)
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

/** The number under the barcode, typed: looked up as the camera's reading is once it is 8 to 14 digits. */
@Composable
private fun TypeNumberDialog(onDismiss: () -> Unit, onLookUp: (String) -> Unit) {
    val t = LocalStrings.current
    var number by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(t(IngredientsMsg.CAMERA_TYPE_TITLE)) },
        text = {
            AppTextField(
                number, { number = it },
                placeholder = { Text(t(IngredientsMsg.CAMERA_TYPE_FIELD)) },
                singleLine = true,
                keyboardOptions = Typing.Plain.copy(keyboardType = KeyboardType.Number),
                description = t(IngredientsMsg.CAMERA_TYPE_TITLE),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = { TextButton(enabled = barcodeIn(number) != null, onClick = { onLookUp(number) }) { Text(t(IngredientsMsg.LOOKUP)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(t(CommonMsg.CANCEL)) } },
    )
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}
